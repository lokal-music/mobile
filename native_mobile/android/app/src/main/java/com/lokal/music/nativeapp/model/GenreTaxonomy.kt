package com.lokal.music.nativeapp.model

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.MusicVideo
import androidx.compose.material.icons.filled.Piano
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Radio
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import kotlin.math.max

/**
 * 1:1 port of Flutter's `lokal_genre_taxonomy.dart`, `lokal_genres.dart`, and `lokal_genre_palette.dart`.
 * Synced with desktop `electron/genreTaxonomy.json` — never mutates file metadata.
 */
data class GenreGroup(
    val name: String,
    val tracks: List<Track>,
    val isUnclassified: Boolean = false
)

data class GenreSummary(
    val genres: List<GenreGroup>,
    val noGenre: List<Track>
)

data class GenreTone(
    val base: Color,
    val highlight: Color,
    val icon: ImageVector,
    val italic: Boolean = false
)

object GenreTaxonomy {
    private const val MINIMUM_OTHER_TRACKS = 2

    private val groups: List<Pair<String, List<String>>> = listOf(
        "Soundtrack" to listOf("soundtrack", "soundtracks", "ost", "original soundtrack", "original motion picture soundtrack", "motion picture soundtrack", "film soundtrack", "movie soundtrack", "film score", "movie score", "score", "tv soundtrack", "television soundtrack", "soundtrack music", "film music", "stage and screen", "musical theatre", "саундтрек", "movie music", "television score", "cinematic score", "Video Game Music", "vgm", "video game", "videogame", "video games", "video games music", "video game soundtrack", "video game soundtracks", "video game ost", "game music", "video game score", "game soundtrack", "game ost", "game score", "video game original soundtrack", "video game remix", "video game remixes", "game background music", "game bgm", "game music soundtrack", "gaming music", "chiptune game music", "game soundtracks", "vgm remix", "video game themes"),
        "Anime" to listOf("anime", "anime music", "anime soundtrack", "anime ost", "anime opening", "anime ending", "anime song", "anime theme", "anisong", "anison", "japanese animation music", "japanese anime music", "anime op", "anime ed", "anisongs"),
        "Pop" to listOf("pop", "pop music", "indie pop", "dance pop", "dream pop", "art pop", "synthpop", "synth pop", "electropop", "electro pop", "teen pop", "power pop", "baroque pop", "chamber pop", "k-pop", "kpop", "j-pop", "jpop", "c-pop", "cpop", "mandopop", "cantopop", "korean pop", "japanese pop", "chinese pop", "pop ballad", "поп", "city pop", "japanese city pop", "hyperpop", "bedroom pop", "alternative pop", "alt pop", "dark pop", "indie dream pop", "art pop rock", "experimental pop", "sophisti pop"),
        "Rock" to listOf("rock", "rock music", "classic rock", "hard rock", "soft rock", "alternative rock", "alt rock", "indie rock", "garage rock", "arena rock", "southern rock", "psychedelic rock", "progressive rock", "prog rock", "post rock", "post-rock", "math rock", "grunge", "pop punk", "punk rock", "punk", "post punk", "post-punk", "emo", "skate punk", "new wave", "gothic rock", "industrial rock", "rock and roll", "rock n roll", "rockabilly", "britpop", "country rock", "blues rock", "pop rock", "art rock", "рэп рок", "рок", "j-rock", "visual kei", "shoegaze", "hardcore punk", "post hardcore", "psychedelic pop rock", "folk rock", "garage punk", "alt metal rock"),
        "Metal" to listOf("metal", "heavy metal", "death metal", "black metal", "thrash metal", "doom metal", "power metal", "symphonic metal", "folk metal", "metalcore", "deathcore", "nu metal", "numetal", "alternative metal", "progressive metal", "prog metal", "sludge metal", "speed metal", "gothic metal", "melodic death metal", "djent", "industrial metal", "melodic metalcore", "symphonic black metal", "blackgaze", "grindcore", "post metal"),
        "Electronic" to listOf("electronic", "electronic music", "electronica", "edm", "electronic dance music", "dance", "dance music", "house", "deep house", "progressive house", "tech house", "techno", "trance", "trance music", "dubstep", "drum and bass", "drum bass", "dnb", "d&b", "jungle", "breakbeat", "hardstyle", "future bass", "electro", "electro house", "synthwave", "retrowave", "vaporwave", "chillwave", "downtempo", "trip hop", "triphop", "big beat", "indietronica", "idm", "intelligent dance music", "electronic rock", "chiptune", "chip tune", "chip music", "8 bit", "8-bit", "ambient techno", "rave", "electronic body music", "ebm", "электронная музыка", "afro house", "uk garage", "2 step", "garage house", "melodic techno", "minimal techno", "organic house", "bass house", "future house", "future garage", "liquid dnb", "liquid drum and bass", "drum 'n' bass", "hard techno", "psytrance", "goa trance", "progressive trance", "electro swing", "gqom", "amapiano", "jazz house", "lofi house", "hardcore techno", "uk funky", "neurofunk", "liquid funk", "deep dubstep", "jersey club", "footwork", "juke", "bassline", "bassline house", "dub techno", "minimal house", "minimal tech", "deep tech", "microhouse", "acid house", "acid techno", "acid trance", "progressive psytrance", "darkpsy", "forest psytrance", "melodic house", "electroclash"),
        "Hip-Hop" to listOf("hip hop", "hip-hop", "hiphop", "rap", "rap music", "trap", "drill", "boom bap", "lofi hip hop", "lo-fi hip-hop", "alternative hip hop", "conscious hip hop", "instrumental hip hop", "cloud rap", "рэп", "melodic rap", "gangsta rap", "gangster rap", "uk drill", "cloud hip hop", "jazz rap", "lofi rap", "pop rap", "emo rap", "industrial rap", "alternative rap", "horrorcore", "conscious rap", "jazz hop", "afro trap", "g drill"),
        "R&B / Soul" to listOf("r&b", "r and b", "rnb", "rhythm and blues", "rhythm & blues", "contemporary r&b", "contemporary rnb", "soul", "neo soul", "neosoul", "funk", "funky", "disco", "motown", "quiet storm", "new jack swing", "g funk", "g-funk", "p funk", "p-funk", "blue-eyed soul", "alternative r&b", "alt r&b", "soul music", "contemporary soul", "southern soul", "funk music", "nu disco", "boogie funk", "electro funk", "boogie soul", "psychedelic soul", "soul jazz"),
        "Jazz" to listOf("jazz", "smooth jazz", "acid jazz", "bebop", "be-bop", "swing", "jazz fusion", "fusion jazz", "free jazz", "nu jazz", "big band", "vocal jazz", "ragtime", "dixieland", "spiritual jazz", "cool jazz", "hard bop", "modal jazz", "jazz funk", "latin jazz", "jazz rock fusion", "avant garde jazz"),
        "Classical" to listOf("classical", "classical music", "orchestral", "orchestral music", "baroque", "baroque music", "chamber music", "opera", "symphony", "symphonic", "contemporary classical", "minimalism", "neoclassical", "romantic classical", "medieval", "renaissance music", "камерная музыка", "modern classical", "contemporary orchestral", "minimalist classical"),
        "Country" to listOf("country", "country music", "bluegrass", "americana", "outlaw country", "country pop", "modern country", "traditional country", "honky tonk", "alt-country", "indie country"),
        "Folk" to listOf("folk", "folk music", "indie folk", "traditional folk", "singer-songwriter", "singer songwriter", "acoustic", "acoustic music", "neofolk", "traditional", "traditional music", "celtic folk", "folk acoustic", "contemporary folk", "indie acoustic folk", "psychedelic folk", "experimental folk"),
        "Blues" to listOf("blues", "blues music", "delta blues", "chicago blues", "country blues", "electric blues", "modern blues"),
        "Reggae & Ska" to listOf("reggae", "reggae music", "ska", "dub", "dancehall", "roots reggae", "rocksteady", "lovers rock", "reggae fusion", "dub reggae", "reggae dancehall"),
        "Latin" to listOf("latin", "latin music", "latin pop", "latin urban", "reggaeton", "salsa", "bachata", "cumbia", "merengue", "regional mexican", "norteño", "norteno", "tango", "bossa nova", "samba", "mariachi", "urbano latino", "latin dance", "latin alternative", "latin trap", "latin house", "latin hip hop", "flamenco pop"),
        "World" to listOf("world", "world music", "afrobeat", "afrobeats", "afropop", "bollywood", "indian classical", "hindustani classical", "carnatic music", "qawwali", "fado", "flamenco", "klezmer", "ethnic music", "middle eastern", "arabic music", "african music", "highlife", "soukous", "zouk", "kizomba", "raï", "afrosoul", "african pop", "afro fusion", "african fusion", "afro jazz", "desert blues", "ethiopian jazz", "ethio jazz"),
        "Ambient / New Age" to listOf("ambient", "ambient music", "new age", "new-age", "chillout", "chill out", "meditation", "drone", "soundscape", "relaxation", "spa music", "sleep music", "healing music", "cosmic", "dark ambient", "space ambient", "atmospheric ambient", "ambient drone", "space music", "ambient electronic", "atmospheric drone", "cinematic ambient", "ambient electronica"),
        "Gospel & Christian" to listOf("gospel", "gospel music", "christian", "christian music", "contemporary christian", "worship", "praise and worship", "ccm", "religious music", "christian contemporary", "modern gospel", "urban gospel"),
        "Indie / Alternative" to listOf("indie", "independent music", "alternative", "alternative music", "indie alternative", "indie music", "alternative indie"),
        "Other" to listOf("other", "misc", "miscellaneous", "uncategorized", "various")
    )

    private val hints: List<Pair<String, List<String>>> = listOf(
        "Soundtrack" to listOf("soundtrack", "film score", "movie score", "television score", "cinematic score", "motion picture score", "original score", "video game", "videogame", "game soundtrack", "game music", "game score", "game ost", "gaming music", "vgm"),
        "Anime" to listOf("anime", "anisong", "anison"),
        "Pop" to listOf("pop", "hyperpop", "synthpop", "electropop", "dreampop", "shibuya kei", "schlager"),
        "Rock" to listOf("rock", "punk", "grunge", "shoegaze", "screamo", "psychobilly", "post hardcore", "posthardcore", "hardcore punk", "emo", "rockabilly"),
        "Metal" to listOf("metal", "metalcore", "deathcore", "grindcore", "djent", "blackgaze", "sludgecore"),
        "Electronic" to listOf("electronic", "electronica", "techno", "house", "trance", "dubstep", "drum and bass", "dnb", "breakbeat", "synthwave", "vaporwave", "hardstyle", "electro", "idm", "jungle", "garage", "glitch", "breakcore", "speedcore", "gabber", "psybient", "downtempo", "trip hop", "future bass", "chiptune", "witch house"),
        "Hip-Hop" to listOf("hip hop", "hiphop", "rap", "trap", "drill", "boom bap", "grime", "phonk", "plugg", "plugg n b", "cloudrap"),
        "R&B / Soul" to listOf("rnb", "r and b", "r b", "soul", "funk", "disco", "boogie", "motown", "quiet storm", "new jack swing", "neo soul"),
        "Jazz" to listOf("jazz", "bebop", "hard bop", "swing", "ragtime", "dixieland", "big band", "jazzfusion"),
        "Classical" to listOf("classical", "orchestral", "opera", "baroque", "concerto", "symphony", "symphonic", "chamber music", "requiem", "sonata", "neoclassical"),
        "Country" to listOf("country", "bluegrass", "americana", "honky tonk", "outlaw country", "alt country"),
        "Folk" to listOf("folk", "acoustic folk", "singer songwriter", "neofolk"),
        "Blues" to listOf("blues", "delta blues", "chicago blues"),
        "Reggae & Ska" to listOf("reggae", "ska", "dancehall", "rocksteady", "dub", "lovers rock"),
        "Latin" to listOf("latin", "reggaeton", "salsa", "bachata", "cumbia", "merengue", "mariachi", "bossa nova", "samba", "tango", "norteno", "forro", "corrido"),
        "World" to listOf("world", "afrobeat", "afrobeats", "afropop", "highlife", "soukous", "zouk", "kizomba", "rai", "raï", "arabesk", "gnawa", "qawwali", "bhangra", "bollywood", "klezmer", "flamenco", "mbalax", "afroswing"),
        "Ambient / New Age" to listOf("ambient", "new age", "chillout", "drone", "soundscape", "meditation", "space music", "relaxation"),
        "Gospel & Christian" to listOf("gospel", "christian", "worship", "ccm", "spirituals"),
        "Indie / Alternative" to listOf("indie", "alternative", "independent")
    )

    private val noise: Set<String> = setOf(
        "none", "null", "undefined", "unknown", "unk", "na", "notapplicable", "notset",
        "unspecified", "nogenre", "genre", "genreid", "unknowngenre", "karaoke",
        "karaokeplain", "instrumental", "instrumentals", "speech", "spokenword",
        "audiobook", "audiobooks", "podcast", "podcasts", "soundeffect", "soundeffects",
        "music", "audio", "nonmusic", "notmusic", "unclassified", "рэпкараоке", "караоке",
        "karaoke_plain"
    )

    private val splitRegex = Regex("[\\\\/;,|]")
    private val wsRegex = Regex("\\s+")
    private val nonAlnumRegex = Regex("[^\\p{L}\\p{N}]+")
    private val combiningMarks = Regex("[\\u0300-\\u036f]")
    private val digitsOnly = Regex("^\\d+$")

    private fun foldLatin(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input.lowercase()) {
            when (ch) {
                'à', 'á', 'â', 'ã', 'ä', 'å' -> sb.append('a')
                'æ' -> sb.append("ae")
                'ç' -> sb.append('c')
                'è', 'é', 'ê', 'ë' -> sb.append('e')
                'ì', 'í', 'î', 'ï' -> sb.append('i')
                'ñ' -> sb.append('n')
                'ò', 'ó', 'ô', 'õ', 'ö', 'ø' -> sb.append('o')
                'œ' -> sb.append("oe")
                'ß' -> sb.append("ss")
                'þ' -> sb.append("th")
                'ù', 'ú', 'û', 'ü' -> sb.append('u')
                'ý', 'ÿ' -> sb.append('y')
                'ł' -> sb.append('l')
                else -> sb.append(ch)
            }
        }
        return combiningMarks.replace(java.text.Normalizer.normalize(sb.toString(), java.text.Normalizer.Form.NFD), "")
    }

    private fun taxonomyKey(raw: String): String =
        nonAlnumRegex.replace(foldLatin(raw), "")

    private fun genreWords(raw: String): String =
        nonAlnumRegex.replace(foldLatin(raw), " ").trim()

    private val aliases: Map<String, String> by lazy {
        buildMap {
            for ((canonical, list) in groups) {
                put(taxonomyKey(canonical), canonical)
                for (a in list) {
                    val k = taxonomyKey(a)
                    if (k.isNotEmpty()) putIfAbsent(k, canonical)
                }
            }
        }
    }

    private val knownKeys: Set<String> by lazy {
        groups.filter { it.first != "Other" }.map { taxonomyKey(it.first) }.toSet()
    }

    private fun inferFamily(raw: String): String? {
        val words = genreWords(raw)
        if (words.isEmpty()) return null
        val padded = " $words "
        var matched: String? = null
        var sawIndie = false
        for ((family, hList) in hints) {
            val hit = hList.any { padded.contains(" $it ") }
            if (!hit) continue
            if (family == "Indie / Alternative") {
                sawIndie = true
                continue
            }
            if (matched != null && matched != family) return null
            matched = family
        }
        return matched ?: if (sawIndie) "Indie / Alternative" else null
    }

    fun normalizeGenreName(raw: String): String? {
        val key = taxonomyKey(raw)
        if (key.isEmpty() || digitsOnly.matches(key) || key in noise) return null
        aliases[key]?.let { return it }
        return inferFamily(raw) ?: "Other"
    }

    fun splitGenres(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        val seen = HashSet<String>()
        return splitRegex.split(raw)
            .map { wsRegex.replace(it.trim(), " ") }
            .filter { it.isNotEmpty() && seen.add(it.lowercase()) }
    }

    fun trackGenres(track: Track): List<String> {
        val out = LinkedHashSet<String>()
        for (part in splitGenres(track.genre)) {
            normalizeGenreName(part)?.let { out.add(it) }
        }
        return out.toList()
    }

    fun summarize(tracks: List<Track>): GenreSummary {
        val sorted = tracks.sortedByDescending { it.addedAt }
        val rawMap = LinkedHashMap<String, MutableList<Track>>()
        var otherCount = 0
        for (t in sorted) {
            val cats = trackGenres(t)
            if ("Other" in cats) otherCount++
        }
        val noGenre = mutableListOf<Track>()
        for (t in sorted) {
            val cats = trackGenres(t)
            val hasKnown = cats.any { taxonomyKey(it) in knownKeys }
            val visible = cats.filter { c ->
                if (c == "Other") !hasKnown && otherCount >= MINIMUM_OTHER_TRACKS else true
            }
            if (visible.isEmpty()) {
                noGenre.add(t)
            } else {
                for (c in visible) {
                    rawMap.getOrPut(c) { mutableListOf() }.add(t)
                }
            }
        }
        val groupsList = rawMap.entries
            .map { GenreGroup(it.key, it.value) }
            .sortedWith(compareByDescending<GenreGroup> { it.tracks.size }.thenBy { it.name.lowercase() })
        return GenreSummary(groupsList, noGenre)
    }

    private val paletteTones: List<GenreTone> = listOf(
        GenreTone(Color(0xFF503787), Color(0xFF8260D1), Icons.Default.GraphicEq),         // 0 jazz
        GenreTone(Color(0xFF866011), Color(0xFF966B18), Icons.Default.MusicNote),         // 1 afro/world
        GenreTone(Color(0xFF23503D), Color(0xFF307755), Icons.Default.Album, true),       // 2 indie
        GenreTone(Color(0xFF075B79), Color(0xFF116C8F), Icons.Default.Audiotrack),        // 3 r&b/soul
        GenreTone(Color(0xFF713B55), Color(0xFFA45D7F), Icons.Default.MusicVideo, true),  // 4 rock
        GenreTone(Color(0xFF514F80), Color(0xFF5E68A0), Icons.Default.Piano),             // 5 electronic
        GenreTone(Color(0xFF854D28), Color(0xFF985C35), Icons.Default.Headphones),        // 6 fallback
        GenreTone(Color(0xFF22586B), Color(0xFF28748A), Icons.Default.Equalizer, true),   // 7 hip-hop
        GenreTone(Color(0xFF4C6224), Color(0xFF60762F), Icons.Default.LibraryMusic),      // 8 fallback
        GenreTone(Color(0xFF76404A), Color(0xFFA9616D), Icons.Default.Radio, true),       // 9 pop
        GenreTone(Color(0xFF36517A), Color(0xFF496F9C), Icons.Default.MusicNote),         // 10 classical
        GenreTone(Color(0xFF604784), Color(0xFF795F9E), Icons.Default.QueueMusic, true)   // 11 soundtrack
    )

    fun toneFor(name: String): GenreTone {
        val k = name.trim().lowercase()
        return when {
            k.contains("jazz") -> paletteTones[0]
            k.contains("afro") || k.contains("world") -> paletteTones[1]
            k.contains("indie") || k.contains("alternative") -> paletteTones[2]
            k.contains("r&b") || k.contains("soul") -> paletteTones[3]
            k.contains("rock") || k.contains("metal") -> paletteTones[4]
            k.contains("electronic") || k.contains("dance") -> paletteTones[5]
            k.contains("hip") || k.contains("rap") -> paletteTones[7]
            k.contains("pop") -> paletteTones[9]
            k.contains("classical") -> paletteTones[10]
            k.contains("soundtrack") || k.contains("anime") -> paletteTones[11]
            else -> {
                var h = 0
                for (c in k) {
                    h = (h * 31 + c.code) and 0x7FFFFFFF
                }
                paletteTones[max(0, h) % paletteTones.size]
            }
        }
    }
}
