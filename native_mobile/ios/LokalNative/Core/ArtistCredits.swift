import Foundation

/// 1:1 port of Flutter's `splitArtistCredits` (`lib/core/utils/artist_credits.dart`).
/// Splits multi-artist credits safely while preserving names like "Tyler, the Creator",
/// "Earth, Wind & Fire", and "AC/DC".
func splitArtistCredits(_ raw: String?, keepNames: [String] = []) -> [String] {
    guard let raw else { return [] }
    let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
    if trimmed.isEmpty { return [] }

    let builtIn = [
        "crosby, stills, nash & young",
        "crosby, stills & nash",
        "emerson, lake & palmer",
        "earth, wind & fire",
        "tyler, the creator",
        "simon & garfunkel",
        "syd barrett",
        "pete & bas",
        "pe & ne",
        "ac/dc"
    ]
    let protected = Array(Set(builtIn + keepNames.map { $0.trimmingCharacters(in: .whitespaces).lowercased() }.filter { !$0.isEmpty }))
        .sorted { $0.count > $1.count }

    var work = trimmed
    var restored: [String] = []
    for name in protected {
        let escaped = NSRegularExpression.escapedPattern(for: name)
        guard let re = try? NSRegularExpression(pattern: "(?<![\\p{L}\\p{N}])\(escaped)(?![\\p{L}\\p{N}])", options: [.caseInsensitive]) else { continue }
        let ns = work as NSString
        let matches = re.matches(in: work, range: NSRange(location: 0, length: ns.length))
        if !matches.isEmpty {
            let mutable = NSMutableString(string: work)
            for m in matches.reversed() {
                let idx = restored.count
                restored.append(ns.substring(with: m.range))
                mutable.replaceCharacters(in: m.range, with: "\u{E000}\(idx)\u{E001}")
            }
            work = mutable as String
        }
    }

    let versionKinds = [
        "drum and bass", "drum & bass", "bass boosted", "drum n bass", "future bass",
        "jersey club", "bassboosted", "deep house", "tech house", "uk garage",
        "instrumental", "remastered", "orchestral", "electronic", "breakbeat",
        "hardstyle", "hardcore", "nightcore", "brazilian", "synthwave",
        "cinematic", "reggaeton", "acoustic", "extended", "official",
        "original", "remaster", "hyperpop", "amapiano", "festival",
        "hip-hop", "hip hop", "bootleg", "dubstep", "electro",
        "ambient", "russian", "english", "speed up", "sped up",
        "mashup", "techno", "slowed", "reverb", "trance",
        "jungle", "garage", "remake", "radio", "short",
        "house", "phonk", "drill", "lo-fi", "piano",
        "metal", "chill", "club", "edit", "long",
        "live", "trap", "lofi", "jazz", "rock",
        "funk", "rave", "punk", "epic", "bass",
        "vip", "dub", "dnb", "d&b", "edm",
        "pop", "rap", "emo", "8d"
    ]
    let kindPattern = (versionKinds.map { NSRegularExpression.escapedPattern(for: $0) } + ["\\d{4}"]).joined(separator: "|")
    let kindList = "(?:\(kindPattern))(?:[\\s+&/-]+(?:\(kindPattern)))*"
    let notAnArtist = try? NSRegularExpression(pattern: "^\(kindList)(?:\\s+(?:edit|mix|version))?$", options: [.caseInsensitive])
    let notACredit = try? NSRegularExpression(pattern: "^(?:\(kindList)\\s+)?(?:remix|cover|mix|edit|version|rework|flip)$|^\(kindList)$", options: [.caseInsensitive])
    let roleBefore = try? NSRegularExpression(pattern: "^(?:feat\\.?|ft\\.?|featuring|remix(?:ed)?(?:\\s+by)?|prod\\.?(?:\\s+by)?|produced\\s+by|instr\\.?(?:\\s+by)?)\\s+(.+)$", options: [.caseInsensitive])
    let roleAfter = try? NSRegularExpression(pattern: "^(.+?)\\s+(?:remix|prod\\.?|instr\\.?)$", options: [.caseInsensitive])
    let bracketRe = try? NSRegularExpression(pattern: "\\s*[(\\[]([^()\\[\\]]+?)[)\\]]")

    var featured: [String] = []
    if let bracketRe {
        let mutable = NSMutableString(string: work)
        let matches = bracketRe.matches(in: work, range: NSRange(location: 0, length: mutable.length))
        for m in matches.reversed() {
            let inner = (work as NSString).substring(with: m.range(at: 1)).trimmingCharacters(in: .whitespaces)
            let innerRange = NSRange(location: 0, length: (inner as NSString).length)
            var extracted: String? = nil
            if let r1 = roleBefore?.firstMatch(in: inner, range: innerRange) {
                extracted = (inner as NSString).substring(with: r1.range(at: 1)).trimmingCharacters(in: .whitespaces)
            } else if let r2 = roleAfter?.firstMatch(in: inner, range: innerRange) {
                extracted = (inner as NSString).substring(with: r2.range(at: 1)).trimmingCharacters(in: .whitespaces)
            }
            if let ex = extracted, !ex.isEmpty {
                let exRange = NSRange(location: 0, length: (ex as NSString).length)
                let isNoise = (notAnArtist?.firstMatch(in: ex, range: exRange) != nil)
                if !isNoise {
                    featured.insert(ex, at: 0)
                    mutable.replaceCharacters(in: m.range, with: " ")
                    continue
                }
            }
            if notACredit?.firstMatch(in: inner, range: innerRange) != nil {
                mutable.replaceCharacters(in: m.range, with: " ")
            }
        }
        work = mutable as String
    }

    func splitRegex(_ text: String, pattern: String, keepIfTiny: Bool = false) -> [String] {
        guard let re = try? NSRegularExpression(pattern: pattern, options: [.caseInsensitive]) else { return [text] }
        let ns = text as NSString
        let matches = re.matches(in: text, range: NSRange(location: 0, length: ns.length))
        if matches.isEmpty { return [text] }
        var parts: [String] = []
        var cursor = 0
        for m in matches {
            let len = m.range.location - cursor
            if len >= 0 {
                parts.append(ns.substring(with: NSRange(location: cursor, length: len)))
            }
            cursor = m.range.location + m.range.length
        }
        if cursor <= ns.length {
            parts.append(ns.substring(from: cursor))
        }
        if keepIfTiny && parts.contains(where: { $0.trimmingCharacters(in: .whitespaces).count < 2 }) {
            return [text]
        }
        return parts
    }

    let bareSeeds = splitRegex(work, pattern: "\\s+(?:feat\\.?|ft\\.?|featuring|remixed\\s+by|remix(?:ed)?|produced\\s+by|prod\\.?(?:\\s+by)?|instr\\.?(?:\\s+by)?)\\s+")
    var result: [String] = []
    var seen = Set<String>()
    for seed in bareSeeds + featured {
        for p1 in splitRegex(seed, pattern: "\\s*[;/\\\\]\\s*", keepIfTiny: true) {
            for p2 in splitRegex(p1, pattern: "\\s*,(?!\\s*(?:\\d|(?:the|and|of|a|an)\\b))\\s*") {
                for p3 in splitRegex(p2, pattern: "\\s+(?:&|x|vs\\.?)\\s+", keepIfTiny: true) {
                    var name = p3
                    for (idx, orig) in restored.enumerated() {
                        name = name.replacingOccurrences(of: "\u{E000}\(idx)\u{E001}", with: orig)
                    }
                    let clean = name.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !clean.isEmpty && seen.insert(clean).inserted {
                        result.append(clean)
                    }
                }
            }
        }
    }
    return result
}
