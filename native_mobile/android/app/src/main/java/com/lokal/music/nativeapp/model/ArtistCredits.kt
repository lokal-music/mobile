package com.lokal.music.nativeapp.model

private val KEPT_ARTISTS = listOf(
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
)

private val VERSION_KINDS = listOf(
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
)

private val KIND_PATTERN = (VERSION_KINDS.map { Regex.escape(it) } + listOf("\\d{4}")).joinToString("|")
private val KIND_LIST_REGEX = Regex("^(?:$KIND_PATTERN)(?:[\\s+&/-]+(?:$KIND_PATTERN))*$", RegexOption.IGNORE_CASE)
private val NOT_AN_ARTIST_REGEX = Regex("^(?:$KIND_PATTERN)(?:[\\s+&/-]+(?:$KIND_PATTERN))*(?:\\s+(?:edit|mix|version))?$", RegexOption.IGNORE_CASE)
private val NOT_A_CREDIT_REGEX = Regex(
    "^(?:(?:$KIND_PATTERN)(?:[\\s+&/-]+(?:$KIND_PATTERN))*\\s+)?(?:remix|cover|mix|edit|version|rework|flip)$|^(?:$KIND_PATTERN)(?:[\\s+&/-]+(?:$KIND_PATTERN))*$",
    RegexOption.IGNORE_CASE
)
private val BRACKET_REGEX = Regex("\\s*([(\\[])\\s*([^()\\[\\]]+?)\\s*[)\\]]")
private val ROLE_BEFORE_REGEX = Regex(
    "^(?:feat\\.?|ft\\.?|featuring|remix(?:ed)?(?:\\s+by)?|prod\\.?(?:\\s+by)?|produced\\s+by|instr\\.?(?:\\s+by)?)\\s+(.+)$",
    RegexOption.IGNORE_CASE
)
private val ROLE_AFTER_REGEX = Regex("^(.+?)\\s+(?:remix|prod\\.?|instr\\.?)$", RegexOption.IGNORE_CASE)
private val BARE_ROLES_REGEX = Regex(
    "\\s+(?:feat\\.?|ft\\.?|featuring|remixed\\s+by|remix(?:ed)?|produced\\s+by|prod\\.?(?:\\s+by)?|instr\\.?(?:\\s+by)?)\\s+",
    RegexOption.IGNORE_CASE
)
private val LIST_SEP_REGEX = Regex("\\s*[;/\\\\]\\s*")
private val SMART_COMMA_REGEX = Regex("\\s*,(?!\\s*(?:\\d|(?:the|and|of|a|an)\\b))\\s*", RegexOption.IGNORE_CASE)
private val JOINER_REGEX = Regex("\\s+(?:&|x|vs\\.?)\\s+", RegexOption.IGNORE_CASE)

private fun splitUnlessTiny(input: String, regex: Regex): List<String> {
    val parts = input.split(regex)
    return if (parts.size > 1 && parts.all { it.trim().length >= 2 }) {
        parts.map { it.trim() }
    } else {
        listOf(input)
    }
}

/**
 * 1:1 port of Flutter's `splitArtistCredits` (`lib/core/utils/artist_credits.dart`).
 * Splits multi-artist credits safely while preserving names like "Tyler, the Creator",
 * "Earth, Wind & Fire", and "AC/DC".
 */
fun splitArtistCredits(raw: String?, keepNames: Collection<String> = emptyList()): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    var work = raw.trim()
    val restored = mutableListOf<String>()

    val protected = (KEPT_ARTISTS + keepNames.map { it.trim().lowercase() })
        .filter { it.isNotEmpty() }
        .distinct()
        .sortedByDescending { it.length }

    for (name in protected) {
        val pat = Regex("(?<![\\p{L}\\p{N}])${Regex.escape(name)}(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
        if (pat.containsMatchIn(work)) {
            work = pat.replace(work) { m ->
                val idx = restored.size
                restored.add(m.value)
                "\uE000$idx\uE001"
            }
        }
    }

    val featured = mutableListOf<String>()
    val main = BRACKET_REGEX.replace(work) { m ->
        val inner = m.groupValues[2].trim()
        val roleNames = ROLE_BEFORE_REGEX.matchEntire(inner)?.groupValues?.get(1)?.trim()
            ?: ROLE_AFTER_REGEX.matchEntire(inner)?.groupValues?.get(1)?.trim()
        if (roleNames != null && roleNames.isNotEmpty() && !NOT_AN_ARTIST_REGEX.matches(roleNames) && !KIND_LIST_REGEX.matches(roleNames)) {
            featured.add(roleNames)
            " "
        } else if (NOT_A_CREDIT_REGEX.matches(inner)) {
            " "
        } else {
            m.value
        }
    }

    val seeds = main.split(BARE_ROLES_REGEX) + featured
    val result = LinkedHashSet<String>()
    for (seed in seeds) {
        for (p1 in splitUnlessTiny(seed, LIST_SEP_REGEX)) {
            for (p2 in p1.split(SMART_COMMA_REGEX)) {
                for (p3 in splitUnlessTiny(p2, JOINER_REGEX)) {
                    var restoredName = p3
                    restored.forEachIndexed { idx, orig ->
                        restoredName = restoredName.replace("\uE000$idx\uE001", orig)
                    }
                    val clean = restoredName.trim()
                    if (clean.isNotEmpty()) result.add(clean)
                }
            }
        }
    }
    return result.toList()
}
