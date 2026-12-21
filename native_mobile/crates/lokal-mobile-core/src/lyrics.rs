use serde::{Deserialize, Serialize};
use std::time::Duration;

use crate::db::LibraryDb;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct LyricsWord {
    pub start_ms: i64,
    pub end_ms: Option<i64>,
    pub text: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct LyricsLine {
    pub start_ms: i64,
    pub end_ms: Option<i64>,
    pub text: String,
    pub words: Vec<LyricsWord>,
    #[serde(default)]
    pub is_backing: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LyricsSearchCandidate {
    pub id: i64,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub duration_sec: i64,
    pub synced: bool,
    pub provider: String,
    pub synced_lyrics: Option<String>,
    pub plain_lyrics: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LyricsDocument {
    pub provider: String,
    pub format: String,
    pub synced: bool,
    pub word_synced: bool,
    pub lines: Vec<LyricsLine>,
    pub plain_text: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct ActiveLyricCursor {
    pub line_index: Option<usize>,
    pub word_index: Option<usize>,
}

pub fn lyrics_cache_key(artist: &str, title: &str, album: Option<&str>) -> String {
    format!(
        "{}|{}|{}",
        artist.trim().to_ascii_lowercase(),
        title.trim().to_ascii_lowercase(),
        album.unwrap_or("").trim().to_ascii_lowercase()
    )
}

/// Parse timestamp strings in formats:
/// - `mm:ss.xx`, `mm:ss.xxx`, `hh:mm:ss.xxx`, `mm:ss`
/// - `12.345s`, `12345ms`
pub fn parse_timestamp_ms(raw: &str) -> Option<i64> {
    let s = raw.trim();
    if s.is_empty() {
        return None;
    }
    if let Some(ms_str) = s.strip_suffix("ms") {
        return ms_str.trim().parse::<f64>().ok().map(|v| v.round() as i64);
    }
    if let Some(sec_str) = s.strip_suffix('s') {
        return sec_str
            .trim()
            .parse::<f64>()
            .ok()
            .map(|v| (v * 1000.0).round() as i64);
    }

    let parts: Vec<&str> = s.split(':').collect();
    match parts.as_slice() {
        [m_str, s_str] => {
            let mins: i64 = m_str.trim().parse().ok()?;
            let secs: f64 = s_str.trim().parse().ok()?;
            Some(mins * 60_000 + (secs * 1000.0).round() as i64)
        }
        [h_str, m_str, s_str] => {
            let hrs: i64 = h_str.trim().parse().ok()?;
            let mins: i64 = m_str.trim().parse().ok()?;
            let secs: f64 = s_str.trim().parse().ok()?;
            Some(hrs * 3_600_000 + mins * 60_000 + (secs * 1000.0).round() as i64)
        }
        _ => None,
    }
}

/// Parse standard LRC and Enhanced Word-Synced LRC (`<mm:ss.xx>word`).
pub fn parse_lrc(raw: &str, provider: &str) -> LyricsDocument {
    let mut lines: Vec<LyricsLine> = Vec::new();
    let mut has_word_sync = false;

    for raw_line in raw.lines() {
        let trimmed = raw_line.trim();
        if trimmed.is_empty() {
            continue;
        }
        let mut cursor = trimmed;
        let mut timestamps: Vec<i64> = Vec::new();

        while cursor.starts_with('[') {
            if let Some(close_idx) = cursor.find(']') {
                let tag = &cursor[1..close_idx];
                if let Some(ms) = parse_timestamp_ms(tag) {
                    timestamps.push(ms);
                    cursor = &cursor[close_idx + 1..];
                } else {
                    // Metadata tag like [ar:...], skip line
                    timestamps.clear();
                    break;
                }
            } else {
                break;
            }
        }

        if timestamps.is_empty() {
            continue;
        }

        let body = cursor.trim();
        let (is_backing, clean_body) = if let Some(rest) = body
            .strip_prefix("[bg:")
            .or_else(|| body.strip_prefix("[BG:"))
        {
            (true, rest.trim_end_matches(']').trim())
        } else if let Some(rest) = body
            .strip_prefix("(bg)")
            .or_else(|| body.strip_prefix("(BG)"))
        {
            (true, rest.trim())
        } else {
            (false, body)
        };
        let (clean_text, words) = parse_enhanced_lrc_words(clean_body);
        if !words.is_empty() {
            has_word_sync = true;
        }

        for ts in timestamps {
            lines.push(LyricsLine {
                start_ms: ts,
                end_ms: None,
                text: clean_text.clone(),
                words: words.clone(),
                is_backing,
            });
        }
    }

    lines.sort_by_key(|l| l.start_ms);
    for i in 0..lines.len() {
        if lines[i].end_ms.is_none() && i + 1 < lines.len() {
            lines[i].end_ms = Some(lines[i + 1].start_ms);
        }
        let line_end = lines[i].end_ms;
        let words_len = lines[i].words.len();
        for w in 0..words_len {
            if lines[i].words[w].end_ms.is_none() {
                lines[i].words[w].end_ms = if w + 1 < words_len {
                    Some(lines[i].words[w + 1].start_ms)
                } else {
                    line_end
                };
            }
        }
    }

    let plain_text = if lines.is_empty() {
        raw.trim().to_string()
    } else {
        lines
            .iter()
            .map(|l| l.text.as_str())
            .collect::<Vec<_>>()
            .join("\n")
    };

    LyricsDocument {
        provider: provider.to_string(),
        format: if has_word_sync {
            "enhanced_lrc".to_string()
        } else if !lines.is_empty() {
            "lrc".to_string()
        } else {
            "plain".to_string()
        },
        synced: !lines.is_empty(),
        word_synced: has_word_sync,
        lines,
        plain_text,
    }
}

fn parse_enhanced_lrc_words(body: &str) -> (String, Vec<LyricsWord>) {
    if !body.contains('<') || !body.contains('>') {
        return (body.to_string(), Vec::new());
    }

    let mut words: Vec<LyricsWord> = Vec::new();
    let mut rest = body;
    let mut full_text = String::new();

    while let Some(open_idx) = rest.find('<') {
        let before = &rest[..open_idx];
        if !before.is_empty() && words.is_empty() {
            full_text.push_str(before);
        }
        let after_open = &rest[open_idx + 1..];
        let Some(close_idx) = after_open.find('>') else {
            break;
        };
        let tag = &after_open[..close_idx];
        let after_close = &after_open[close_idx + 1..];

        if let Some(ts) = parse_timestamp_ms(tag) {
            let next_open = after_close.find('<').unwrap_or(after_close.len());
            let word_text = after_close[..next_open].trim();
            if !word_text.is_empty() {
                if !full_text.is_empty() && !full_text.ends_with(' ') {
                    full_text.push(' ');
                }
                full_text.push_str(word_text);
                words.push(LyricsWord {
                    start_ms: ts,
                    end_ms: None,
                    text: word_text.to_string(),
                });
            }
            rest = &after_close[next_open..];
        } else {
            full_text.push('<');
            full_text.push_str(tag);
            full_text.push('>');
            rest = after_close;
        }
    }

    if words.is_empty() {
        (body.to_string(), Vec::new())
    } else {
        (full_text.trim().to_string(), words)
    }
}

/// Parse TTML lyrics (`<p begin="..." end="...">` and nested `<span begin="..." end="...">`).
pub fn parse_ttml(raw: &str, provider: &str) -> LyricsDocument {
    let mut lines: Vec<LyricsLine> = Vec::new();
    let mut has_word_sync = false;
    let mut scan = raw;

    while let Some(p_start) = find_tag_start(scan, "p") {
        let after_p = &scan[p_start..];
        let Some(open_end) = after_p.find('>') else {
            break;
        };
        let open_tag = &after_p[..open_end + 1];
        let body_start = &after_p[open_end + 1..];
        let Some(close_idx) = body_start.find("</p>") else {
            break;
        };
        let p_body = &body_start[..close_idx];

        let p_begin = extract_xml_attr(open_tag, "begin").and_then(|v| parse_timestamp_ms(&v));
        let p_end = extract_xml_attr(open_tag, "end").and_then(|v| parse_timestamp_ms(&v));
        let p_is_backing = extract_xml_attr(open_tag, "ttm:role")
            .or_else(|| extract_xml_attr(open_tag, "role"))
            .map(|r| r.eq_ignore_ascii_case("x-bg"))
            .unwrap_or(false);

        let mut words = Vec::new();
        let mut span_scan = p_body;
        let mut collected_text = String::new();

        while let Some(s_start) = find_tag_start(span_scan, "span") {
            let after_s = &span_scan[s_start..];
            let Some(s_open_end) = after_s.find('>') else {
                break;
            };
            let s_open_tag = &after_s[..s_open_end + 1];
            let s_body_start = &after_s[s_open_end + 1..];
            let Some(s_close_idx) = s_body_start.find("</span>") else {
                break;
            };
            let s_text = decode_xml_entities(&strip_xml_tags(&s_body_start[..s_close_idx]));
            let s_begin =
                extract_xml_attr(s_open_tag, "begin").and_then(|v| parse_timestamp_ms(&v));
            let s_end = extract_xml_attr(s_open_tag, "end").and_then(|v| parse_timestamp_ms(&v));

            if let Some(sb) = s_begin {
                let cleaned = s_text.trim();
                if !cleaned.is_empty() {
                    if !collected_text.is_empty() && !collected_text.ends_with(' ') {
                        collected_text.push(' ');
                    }
                    collected_text.push_str(cleaned);
                    words.push(LyricsWord {
                        start_ms: sb,
                        end_ms: s_end,
                        text: cleaned.to_string(),
                    });
                }
            }
            span_scan = &s_body_start[s_close_idx + "</span>".len()..];
        }

        let line_text = if !collected_text.is_empty() {
            collected_text.trim().to_string()
        } else {
            decode_xml_entities(&strip_xml_tags(p_body))
                .split_whitespace()
                .collect::<Vec<_>>()
                .join(" ")
        };

        if !words.is_empty() {
            has_word_sync = true;
        }

        if let Some(start_ms) = p_begin.or_else(|| words.first().map(|w| w.start_ms)) {
            if !line_text.is_empty() {
                lines.push(LyricsLine {
                    start_ms,
                    end_ms: p_end,
                    text: line_text,
                    words,
                    is_backing: p_is_backing,
                });
            }
        }

        scan = &body_start[close_idx + "</p>".len()..];
    }

    lines.sort_by_key(|l| l.start_ms);
    let plain_text = lines
        .iter()
        .map(|l| l.text.as_str())
        .collect::<Vec<_>>()
        .join("\n");

    LyricsDocument {
        provider: provider.to_string(),
        format: "ttml".to_string(),
        synced: !lines.is_empty(),
        word_synced: has_word_sync,
        lines,
        plain_text,
    }
}

pub fn parse_auto(raw: &str, provider: &str) -> LyricsDocument {
    let trimmed = raw.trim();
    if trimmed.contains("<tt") || (trimmed.contains("<p ") && trimmed.contains("</p>")) {
        parse_ttml(trimmed, provider)
    } else {
        parse_lrc(trimmed, provider)
    }
}

/// Binary-search active line and active word for a playback position in milliseconds.
pub fn find_active_lyric(doc: &LyricsDocument, position_ms: i64) -> ActiveLyricCursor {
    if doc.lines.is_empty() || position_ms < doc.lines[0].start_ms {
        return ActiveLyricCursor {
            line_index: None,
            word_index: None,
        };
    }

    let idx = doc.lines.partition_point(|line| line.start_ms <= position_ms);
    let line_idx = idx.saturating_sub(1);
    let line = &doc.lines[line_idx];

    let word_index = if line.words.is_empty() || position_ms < line.words[0].start_ms {
        None
    } else {
        let w_idx = line.words.partition_point(|w| w.start_ms <= position_ms);
        Some(w_idx.saturating_sub(1))
    };

    ActiveLyricCursor {
        line_index: Some(line_idx),
        word_index,
    }
}

use std::sync::OnceLock;

fn shared_lyrics_agent() -> &'static ureq::Agent {
    static AGENT: OnceLock<ureq::Agent> = OnceLock::new();
    AGENT.get_or_init(|| {
        ureq::AgentBuilder::new()
            .timeout_connect(Duration::from_secs(5))
            .timeout_read(Duration::from_secs(8))
            .user_agent("Lokal-Mobile/3.8.0 (https://github.com/lokal-music/Mobile)")
            .build()
    })
}

/// Strip common video/noise tags like `(Official Video)`, `[MV]`, `(Lyrics)`, `(feat. ...)`.
pub fn clean_lyrics_query(raw: &str) -> String {
    let mut s = raw.trim().to_string();
    let lower = s.to_ascii_lowercase();
    for marker in [" feat.", " ft.", " featuring "] {
        if let Some(idx) = lower.find(marker) {
            if idx > 0 {
                s.truncate(idx);
                break;
            }
        }
    }
    let mut out = String::with_capacity(s.len());
    let chars: Vec<char> = s.chars().collect();
    let mut i = 0;
    while i < chars.len() {
        let ch = chars[i];
        if ch == '(' || ch == '[' {
            let close = if ch == '(' { ')' } else { ']' };
            if let Some(end_rel) = chars[i + 1..].iter().position(|&c| c == close) {
                let inner: String = chars[i + 1..i + 1 + end_rel].iter().collect();
                let il = inner.to_ascii_lowercase();
                let is_noise = [
                    "official", "video", "audio", "lyric", "lyrics", "mv", "visualizer",
                    "hd", "4k", "remaster", "remastered", "explicit", "clean", "feat", "ft.",
                    "live", "radio edit", "music video",
                ]
                .iter()
                .any(|kw| il.contains(kw));
                if is_noise {
                    i += end_rel + 2;
                    continue;
                }
            }
        }
        out.push(ch);
        i += 1;
    }
    out.split_whitespace().collect::<Vec<_>>().join(" ")
}

fn lyrics_quality_rank(doc: &LyricsDocument) -> u8 {
    if doc.word_synced && doc.synced && !doc.lines.is_empty() {
        3
    } else if doc.synced && !doc.lines.is_empty() {
        2
    } else if !doc.lines.is_empty() || !doc.plain_text.trim().is_empty() {
        1
    } else {
        0
    }
}

fn parse_by_format(raw: &str, provider: &str, format: &str) -> LyricsDocument {
    if format == "ttml" {
        parse_ttml(raw, provider)
    } else if format == "lrc" {
        parse_lrc(raw, provider)
    } else {
        parse_auto(raw, provider)
    }
}

/// Lock-free network fetch across all 8 Flutter lyrics providers.
/// Primary 7 race concurrently (`binilyrics`, `betterlyrics`, `betterlyrics_qq`,
/// `lyricsplus`, `unison`, `lrclib`, `kugou`); `lyricsovh` runs lazily only if all miss.
pub fn fetch_lyrics_network(
    artist: &str,
    title: &str,
    album: Option<&str>,
    duration_sec: Option<u64>,
    provider: &str,
) -> Option<(String, String, String, LyricsDocument)> {
    let agent = shared_lyrics_agent();
    let wanted = provider.trim().to_ascii_lowercase();

    let run_one = |name: &str| -> Option<(String, String, String)> {
        let res = match name {
            "binilyrics" => try_fetch_binilyrics(agent, artist, title, duration_sec),
            "betterlyrics" => try_fetch_better_lyrics(agent, artist, title, album, duration_sec),
            "betterlyrics_qq" => try_fetch_better_lyrics_qq(agent, artist, title, album, duration_sec),
            "lyricsplus" => try_fetch_lyrics_plus(agent, artist, title, album, duration_sec),
            "unison" => try_fetch_unison(agent, artist, title, album, duration_sec),
            "lrclib" => try_fetch_lrclib(agent, artist, title, album, duration_sec),
            "kugou" => try_fetch_kugou(agent, artist, title, duration_sec),
            "lyricsovh" => try_fetch_lyrics_ovh(agent, artist, title),
            _ => None,
        };
        res.map(|(raw, fmt)| (name.to_string(), raw, fmt))
    };

    if wanted != "auto" && !wanted.is_empty() {
        let (prov, raw, fmt) = run_one(&wanted)?;
        let doc = parse_by_format(&raw, &prov, &fmt);
        return if lyrics_quality_rank(&doc) > 0 {
            Some((prov, raw, fmt, doc))
        } else {
            None
        };
    }

    const PRIORITY: [&str; 7] = [
        "binilyrics",
        "betterlyrics",
        "betterlyrics_qq",
        "lyricsplus",
        "unison",
        "lrclib",
        "kugou",
    ];

    let results: Vec<Option<(String, String, String, LyricsDocument)>> = std::thread::scope(|s| {
        let handles: Vec<_> = PRIORITY
            .iter()
            .map(|&name| {
                s.spawn(move || {
                    let (prov, raw, fmt) = run_one(name)?;
                    let doc = parse_by_format(&raw, &prov, &fmt);
                    if lyrics_quality_rank(&doc) > 0 {
                        Some((prov, raw, fmt, doc))
                    } else {
                        None
                    }
                })
            })
            .collect();
        handles.into_iter().map(|h| h.join().ok().flatten()).collect()
    });

    // Prefer highest sync tier (word-synced > line-synced > plain), breaking ties by Flutter priority order.
    let mut best: Option<(u8, usize, String, String, String, LyricsDocument)> = None;
    for (prio_idx, item) in results.into_iter().enumerate() {
        let Some((prov, raw, fmt, doc)) = item else { continue };
        let rank = lyrics_quality_rank(&doc);
        let take = match &best {
            None => true,
            Some((best_rank, best_prio, ..)) => rank > *best_rank || (rank == *best_rank && prio_idx < *best_prio),
        };
        if take {
            best = Some((rank, prio_idx, prov, raw, fmt, doc));
        }
    }

    if let Some((_, _, prov, raw, fmt, doc)) = best {
        return Some((prov, raw, fmt, doc));
    }

    // Lazy fallback: lyrics.ovh (plain text only)
    let (prov, raw, fmt) = run_one("lyricsovh")?;
    let doc = parse_by_format(&raw, &prov, &fmt);
    if lyrics_quality_rank(&doc) > 0 {
        Some((prov, raw, fmt, doc))
    } else {
        None
    }
}

/// Look up cached lyrics in SQLite; if missing and `allow_network == true` (opt-in),
/// race all 8 Flutter lyrics providers and cache the winner.
pub fn fetch_or_get_lyrics(
    db: &LibraryDb,
    artist: &str,
    title: &str,
    album: Option<&str>,
    duration_sec: Option<u64>,
    allow_network: bool,
) -> Result<Option<LyricsDocument>, String> {
    let key = lyrics_cache_key(artist, title, album);
    if let Some((provider, format, raw)) = db.get_cached_lyrics(&key)? {
        return Ok(Some(parse_by_format(&raw, &provider, &format)));
    }
    if !allow_network {
        return Ok(None);
    }
    if let Some((prov, raw, fmt, doc)) = fetch_lyrics_network(artist, title, album, duration_sec, "auto") {
        let _ = db.put_cached_lyrics(&key, &prov, &fmt, &raw);
        return Ok(Some(doc));
    }
    Ok(None)
}

/// Fetch lyrics from a specific provider or `"auto"` (all 8 Flutter providers).
/// When `force_refresh` is true and the network misses, existing cached lyrics are preserved.
pub fn fetch_lyrics_from_provider(
    db: &LibraryDb,
    artist: &str,
    title: &str,
    album: Option<&str>,
    duration_sec: Option<u64>,
    provider: &str,
    force_refresh: bool,
) -> Result<Option<LyricsDocument>, String> {
    let key = lyrics_cache_key(artist, title, album);
    let existing = db.get_cached_lyrics(&key)?;
    let wanted = provider.trim().to_ascii_lowercase();

    if !force_refresh && wanted == "auto" {
        if let Some((prov, format, raw)) = existing {
            return Ok(Some(parse_by_format(&raw, &prov, &format)));
        }
    }

    if let Some((prov, raw, fmt, doc)) = fetch_lyrics_network(artist, title, album, duration_sec, &wanted) {
        let _ = db.put_cached_lyrics(&key, &prov, &fmt, &raw);
        return Ok(Some(doc));
    }

    if let Some((prov, format, raw)) = existing {
        return Ok(Some(parse_by_format(&raw, &prov, &format)));
    }

    Ok(None)
}

/// Manual online lyrics search via LRCLIB search endpoint.
pub fn search_lyrics_online(
    query: &str,
    artist: Option<&str>,
    title: Option<&str>,
) -> Result<Vec<LyricsSearchCandidate>, String> {
    let agent = ureq::AgentBuilder::new()
        .timeout_connect(Duration::from_secs(5))
        .timeout_read(Duration::from_secs(8))
        .user_agent("LokalNative/3.5.0")
        .build();

    let mut req = agent.get("https://lrclib.net/api/search");
    let t = title.unwrap_or("").trim();
    let a = artist.unwrap_or("").trim();
    let q = query.trim();
    if !t.is_empty() && !a.is_empty() {
        req = req.query("track_name", t).query("artist_name", a);
    } else if !q.is_empty() {
        req = req.query("q", q);
    } else if !t.is_empty() {
        req = req.query("q", t);
    } else {
        return Ok(Vec::new());
    }

    let resp = req
        .call()
        .map_err(|e| format!("lrclib search failed: {e}"))?;
    let arr: Vec<serde_json::Value> = resp
        .into_json()
        .map_err(|e| format!("lrclib search json failed: {e}"))?;

    let mut out = Vec::new();
    for item in arr.into_iter().take(25) {
        let id = item.get("id").and_then(|v| v.as_i64()).unwrap_or(0);
        let track_name = item
            .get("trackName")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .to_string();
        let artist_name = item
            .get("artistName")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .to_string();
        let album_name = item
            .get("albumName")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .to_string();
        let duration_sec = item
            .get("duration")
            .and_then(|v| v.as_f64())
            .map(|d| d.round() as i64)
            .unwrap_or(0);
        let synced_lyrics = item
            .get("syncedLyrics")
            .and_then(|v| v.as_str())
            .filter(|s| !s.trim().is_empty())
            .map(|s| s.to_string());
        let plain_lyrics = item
            .get("plainLyrics")
            .and_then(|v| v.as_str())
            .filter(|s| !s.trim().is_empty())
            .map(|s| s.to_string());
        if synced_lyrics.is_none() && plain_lyrics.is_none() {
            continue;
        }
        out.push(LyricsSearchCandidate {
            id,
            title: track_name,
            artist: artist_name,
            album: album_name,
            duration_sec,
            synced: synced_lyrics.is_some(),
            provider: "lrclib".to_string(),
            synced_lyrics,
            plain_lyrics,
        });
    }
    Ok(out)
}

/// Persist a chosen lyrics candidate or imported lyrics text into SQLite and return the parsed doc.
pub fn save_lyrics_cache(
    db: &LibraryDb,
    artist: &str,
    title: &str,
    album: Option<&str>,
    provider: &str,
    format: &str,
    raw: &str,
) -> Result<LyricsDocument, String> {
    let key = lyrics_cache_key(artist, title, album);
    let doc = if format == "ttml" {
        parse_ttml(raw, provider)
    } else {
        parse_lrc(raw, provider)
    };
    db.put_cached_lyrics(&key, provider, format, raw)?;
    Ok(doc)
}

fn detect_lyrics_format(raw: &str) -> String {
    let t = raw.trim_start();
    if t.starts_with("<?xml") || t.starts_with("<tt") || t.contains("<tt ") {
        "ttml".to_string()
    } else if t.contains('[') && t.contains(':') && t.contains(']') {
        "lrc".to_string()
    } else {
        "plain".to_string()
    }
}

fn norm_match_token(s: &str) -> String {
    s.to_lowercase()
        .chars()
        .filter(|c| c.is_alphanumeric())
        .collect()
}

fn try_fetch_binilyrics(
    agent: &ureq::Agent,
    artist: &str,
    title: &str,
    duration_sec: Option<u64>,
) -> Option<(String, String)> {
    let clean_t = clean_lyrics_query(title);
    let clean_a = clean_lyrics_query(artist);
    let mut req = agent
        .get("https://lyrics-api.binimum.org/")
        .query("track", &clean_t)
        .query("artist", &clean_a);
    if let Some(dur) = duration_sec.filter(|&d| d > 0) {
        req = req.query("duration", &dur.to_string());
    }
    let json: serde_json::Value = req.call().ok()?.into_json().ok()?;
    let results = json.get("results")?.as_array()?;
    let target_t = norm_match_token(&clean_t);
    let target_a = norm_match_token(&clean_a);

    let mut best_score = -1i32;
    let mut best_url: Option<String> = None;
    for r in results {
        let lurl = r.get("lyricsUrl").and_then(|v| v.as_str()).unwrap_or("").trim();
        if !lurl.starts_with("https://") {
            continue;
        }
        let rt = norm_match_token(r.get("track_name").and_then(|v| v.as_str()).unwrap_or(""));
        let ra = norm_match_token(r.get("artist_name").and_then(|v| v.as_str()).unwrap_or(""));
        let mut score = 0i32;
        if rt == target_t {
            score += 4;
        } else if !rt.is_empty() && (rt.contains(&target_t) || target_t.contains(&rt)) {
            score += 2;
        } else {
            score -= 3;
        }
        if ra == target_a {
            score += 3;
        } else if !ra.is_empty() && (ra.contains(&target_a) || target_a.contains(&ra)) {
            score += 1;
        } else {
            score -= 2;
        }
        if let (Some(want), Some(got)) = (duration_sec.filter(|&d| d > 0), r.get("duration").and_then(|v| v.as_f64())) {
            let diff = (got - want as f64).abs();
            if diff <= 3.0 {
                score += 2;
            } else if diff > 12.0 {
                score -= 2;
            }
        }
        match r.get("timing_type").and_then(|v| v.as_str()).unwrap_or("") {
            "word" => score += 3,
            "line" => score += 1,
            _ => {}
        }
        if score > best_score {
            best_score = score;
            best_url = Some(lurl.to_string());
        }
    }
    let lyrics_url = best_url?;
    let raw = agent.get(&lyrics_url).call().ok()?.into_string().ok()?;
    let trimmed = raw.trim();
    if trimmed.is_empty() || trimmed.starts_with('{') {
        return None;
    }
    Some((trimmed.to_string(), detect_lyrics_format(trimmed)))
}

fn try_fetch_better_lyrics_common(
    agent: &ureq::Agent,
    endpoint: &str,
    artist: &str,
    title: &str,
    album: Option<&str>,
    duration_sec: Option<u64>,
) -> Option<(String, String)> {
    let mut req = agent
        .get(endpoint)
        .query("s", &clean_lyrics_query(title))
        .query("a", &clean_lyrics_query(artist));
    if let Some(alb) = album.filter(|a| !a.trim().is_empty()) {
        req = req.query("al", alb);
    }
    if let Some(dur) = duration_sec.filter(|&d| d > 0) {
        req = req.query("d", &dur.to_string());
    }
    let body = req.call().ok()?.into_string().ok()?;
    let trimmed = body.trim();
    if trimmed.is_empty() {
        return None;
    }
    // Reject JSON error payloads per Flutter betterlyrics contract; also accept JSON only if it has a non-empty `ttml` string.
    if trimmed.starts_with('{') {
        if let Ok(json) = serde_json::from_str::<serde_json::Value>(trimmed) {
            if let Some(ttml) = json.get("ttml").and_then(|v| v.as_str()).filter(|s| !s.trim().is_empty()) {
                return Some((ttml.trim().to_string(), detect_lyrics_format(ttml)));
            }
        }
        return None;
    }
    Some((trimmed.to_string(), detect_lyrics_format(trimmed)))
}

fn try_fetch_better_lyrics(
    agent: &ureq::Agent,
    artist: &str,
    title: &str,
    album: Option<&str>,
    duration_sec: Option<u64>,
) -> Option<(String, String)> {
    try_fetch_better_lyrics_common(agent, "https://lyrics-api.boidu.dev/getLyrics", artist, title, album, duration_sec)
}

fn try_fetch_better_lyrics_qq(
    agent: &ureq::Agent,
    artist: &str,
    title: &str,
    album: Option<&str>,
    duration_sec: Option<u64>,
) -> Option<(String, String)> {
    try_fetch_better_lyrics_common(agent, "https://lyrics-api.boidu.dev/qq/getLyrics", artist, title, album, duration_sec)
}

fn try_fetch_unison(
    agent: &ureq::Agent,
    artist: &str,
    title: &str,
    album: Option<&str>,
    duration_sec: Option<u64>,
) -> Option<(String, String)> {
    let mut req = agent
        .get("https://unison.boidu.dev/lyrics")
        .query("song", &clean_lyrics_query(title))
        .query("artist", &clean_lyrics_query(artist));
    if let Some(alb) = album.filter(|a| !a.trim().is_empty()) {
        req = req.query("album", alb);
    }
    if let Some(dur) = duration_sec.filter(|&d| d > 0) {
        req = req.query("duration", &dur.to_string());
    }
    let json: serde_json::Value = req.call().ok()?.into_json().ok()?;
    if json.get("success").and_then(|v| v.as_bool()) != Some(true) {
        return None;
    }
    let raw = json.get("data")?.get("lyrics")?.as_str()?.trim();
    if raw.is_empty() {
        return None;
    }
    Some((raw.to_string(), detect_lyrics_format(raw)))
}

fn fmt_lrc_ts(ms: u64) -> String {
    let mins = ms / 60_000;
    let secs = (ms % 60_000) / 1_000;
    let centis = (ms % 1_000) / 10;
    format!("{mins:02}:{secs:02}.{centis:02}")
}

/// Normalize LyricsPlus v2 JSON `{ "lyrics": [ { "time", "text", "syllabus": [...] } ] }` into enhanced LRC.
pub fn normalize_lyricsplus_v2(json: &serde_json::Value) -> Option<(String, String)> {
    if let Some(ttml) = json.get("ttml").and_then(|v| v.as_str()).filter(|s| !s.trim().is_empty()) {
        return Some((ttml.trim().to_string(), "ttml".to_string()));
    }
    if let Some(lrc) = json
        .get("lrc")
        .or_else(|| json.get("syncedLyrics"))
        .and_then(|v| v.as_str())
        .filter(|s| !s.trim().is_empty())
    {
        return Some((lrc.trim().to_string(), detect_lyrics_format(lrc)));
    }
    let arr = json.get("lyrics")?.as_array()?;
    let mut lines_out = Vec::new();
    let mut plain_out = Vec::new();
    let mut any_timed = false;
    for entry in arr {
        let line_ms = entry.get("time").and_then(|v| v.as_f64()).filter(|&t| t >= 0.0 && t.is_finite()).map(|t| t as u64);
        let text = entry.get("text").and_then(|v| v.as_str()).unwrap_or("").trim();
        let syllabus = entry.get("syllabus").and_then(|v| v.as_array());
        if let Some(ms) = line_ms {
            if let Some(syls) = syllabus.filter(|s| !s.is_empty()) {
                let mut row = format!("[{}]", fmt_lrc_ts(ms));
                let mut pushed_any = false;
                for syl in syls {
                    let stext = syl.get("text").and_then(|v| v.as_str()).unwrap_or("");
                    if stext.is_empty() {
                        continue;
                    }
                    if let Some(sms) = syl.get("time").and_then(|v| v.as_f64()).filter(|&t| t >= 0.0 && t.is_finite()).map(|t| t as u64) {
                        row.push_str(&format!("<{}>{}", fmt_lrc_ts(sms), stext));
                        pushed_any = true;
                        any_timed = true;
                    } else {
                        row.push_str(stext);
                        pushed_any = true;
                    }
                }
                if pushed_any {
                    lines_out.push(row);
                    if !text.is_empty() {
                        plain_out.push(text.to_string());
                    }
                    continue;
                }
            }
            if !text.is_empty() {
                lines_out.push(format!("[{}]{text}", fmt_lrc_ts(ms)));
                plain_out.push(text.to_string());
                any_timed = true;
            }
        } else if !text.is_empty() {
            plain_out.push(text.to_string());
        }
    }
    if any_timed && !lines_out.is_empty() {
        Some((lines_out.join("\n"), "lrc".to_string()))
    } else if !plain_out.is_empty() {
        Some((plain_out.join("\n"), "plain".to_string()))
    } else {
        None
    }
}

fn try_fetch_lyrics_plus(
    agent: &ureq::Agent,
    artist: &str,
    title: &str,
    album: Option<&str>,
    duration_sec: Option<u64>,
) -> Option<(String, String)> {
    const HOSTS: [&str; 3] = [
        "lyricsplus.binimum.org",
        "lyricsplus.atomix.one",
        "lyricsplus.prjktla.my.id",
    ];
    let clean_t = clean_lyrics_query(title);
    let clean_a = clean_lyrics_query(artist);
    for host in HOSTS {
        let mut req = agent
            .get(&format!("https://{host}/v2/lyrics/get"))
            .query("title", &clean_t)
            .query("artist", &clean_a);
        if let Some(alb) = album.filter(|a| !a.trim().is_empty()) {
            req = req.query("album", alb);
        }
        if let Some(dur) = duration_sec.filter(|&d| d > 0) {
            req = req.query("duration", &dur.to_string());
        }
        if let Ok(resp) = req.call() {
            if let Ok(json) = resp.into_json::<serde_json::Value>() {
                if let Some(res) = normalize_lyricsplus_v2(&json) {
                    return Some(res);
                }
            }
        }
    }
    None
}

fn lrclib_get_one(
    agent: &ureq::Agent,
    artist: &str,
    title: &str,
    album: Option<&str>,
    duration_sec: Option<u64>,
) -> Option<(String, String)> {
    let mut req = agent
        .get("https://lrclib.net/api/get")
        .set("Accept", "application/json")
        .query("artist_name", artist)
        .query("track_name", title);
    if let Some(alb) = album.filter(|a| !a.trim().is_empty()) {
        req = req.query("album_name", alb);
    }
    if let Some(dur) = duration_sec.filter(|&d| d > 0) {
        req = req.query("duration", &dur.to_string());
    }
    let json: serde_json::Value = req.call().ok()?.into_json().ok()?;
    if let Some(synced) = json.get("syncedLyrics").and_then(|v| v.as_str()).filter(|s| !s.trim().is_empty()) {
        return Some((synced.to_string(), "lrc".to_string()));
    }
    if let Some(plain) = json.get("plainLyrics").and_then(|v| v.as_str()).filter(|s| !s.trim().is_empty()) {
        return Some((plain.to_string(), "plain".to_string()));
    }
    None
}

fn try_fetch_lrclib(
    agent: &ureq::Agent,
    artist: &str,
    title: &str,
    album: Option<&str>,
    duration_sec: Option<u64>,
) -> Option<(String, String)> {
    if let Some(hit) = lrclib_get_one(agent, artist, title, album, duration_sec) {
        return Some(hit);
    }
    let clean_t = clean_lyrics_query(title);
    let clean_a = clean_lyrics_query(artist);
    if clean_t != title || clean_a != artist {
        if let Some(hit) = lrclib_get_one(agent, &clean_a, &clean_t, album, duration_sec) {
            return Some(hit);
        }
    }
    // Search fallback filtered by ±5s duration and normalized title/artist match.
    let resp = agent
        .get("https://lrclib.net/api/search")
        .set("Accept", "application/json")
        .query("artist_name", &clean_a)
        .query("track_name", &clean_t)
        .call()
        .ok()?;
    let arr: Vec<serde_json::Value> = resp.into_json().ok()?;
    let target_t = norm_match_token(&clean_t);
    let target_a = norm_match_token(&clean_a);
    let mut best_plain: Option<String> = None;
    for item in arr {
        let rt = norm_match_token(item.get("trackName").and_then(|v| v.as_str()).unwrap_or(""));
        let ra = norm_match_token(item.get("artistName").and_then(|v| v.as_str()).unwrap_or(""));
        if rt != target_t && !rt.contains(&target_t) && !target_t.contains(&rt) {
            continue;
        }
        if ra != target_a && !ra.contains(&target_a) && !target_a.contains(&ra) {
            continue;
        }
        if let (Some(want), Some(got)) = (duration_sec.filter(|&d| d > 0), item.get("duration").and_then(|v| v.as_f64())) {
            if (got - want as f64).abs() > 5.0 {
                continue;
            }
        }
        if let Some(synced) = item.get("syncedLyrics").and_then(|v| v.as_str()).filter(|s| !s.trim().is_empty()) {
            return Some((synced.to_string(), "lrc".to_string()));
        }
        if best_plain.is_none() {
            if let Some(plain) = item.get("plainLyrics").and_then(|v| v.as_str()).filter(|s| !s.trim().is_empty()) {
                best_plain = Some(plain.to_string());
            }
        }
    }
    best_plain.map(|p| (p, "plain".to_string()))
}

pub fn base64_decode(input: &str) -> Option<Vec<u8>> {
    fn val(b: u8) -> Option<u8> {
        match b {
            b'A'..=b'Z' => Some(b - b'A'),
            b'a'..=b'z' => Some(b - b'a' + 26),
            b'0'..=b'9' => Some(b - b'0' + 52),
            b'+' | b'-' => Some(62),
            b'/' | b'_' => Some(63),
            _ => None,
        }
    }
    let bytes: Vec<u8> = input.bytes().filter(|b| !b.is_ascii_whitespace()).collect();
    let mut out = Vec::with_capacity(bytes.len() * 3 / 4);
    let mut i = 0;
    while i < bytes.len() {
        let a = val(bytes[i])?;
        let b = if i + 1 < bytes.len() && bytes[i + 1] != b'=' { val(bytes[i + 1])? } else { break };
        out.push((a << 2) | (b >> 4));
        if i + 2 < bytes.len() && bytes[i + 2] != b'=' {
            let c = val(bytes[i + 2])?;
            out.push(((b & 0x0f) << 4) | (c >> 2));
            if i + 3 < bytes.len() && bytes[i + 3] != b'=' {
                let d = val(bytes[i + 3])?;
                out.push(((c & 0x03) << 6) | d);
            }
        }
        i += 4;
    }
    Some(out)
}

fn try_fetch_kugou(
    agent: &ureq::Agent,
    artist: &str,
    title: &str,
    duration_sec: Option<u64>,
) -> Option<(String, String)> {
    let clean_t = clean_lyrics_query(title);
    let clean_a = clean_lyrics_query(artist);
    let keyword = format!("{clean_a} - {clean_t}");
    let dur_ms = duration_sec.unwrap_or(0) * 1000;
    let search_json: serde_json::Value = agent
        .get("https://lyrics.kugou.com/search")
        .query("ver", "1")
        .query("man", "yes")
        .query("client", "pc")
        .query("keyword", &keyword)
        .query("duration", &dur_ms.to_string())
        .call()
        .ok()?
        .into_json()
        .ok()?;
    let candidates = search_json.get("candidates")?.as_array()?;
    let chosen = candidates.iter().find(|c| {
        let cdur = c.get("duration").and_then(|v| v.as_f64()).unwrap_or(0.0);
        dur_ms == 0 || (cdur - dur_ms as f64).abs() <= 8000.0
    })?;
    let id = chosen.get("id").and_then(|v| v.as_str())?;
    let accesskey = chosen.get("accesskey").and_then(|v| v.as_str())?;
    let dl_json: serde_json::Value = agent
        .get("https://lyrics.kugou.com/download")
        .query("fmt", "lrc")
        .query("charset", "utf8")
        .query("client", "pc")
        .query("ver", "1")
        .query("id", id)
        .query("accesskey", accesskey)
        .call()
        .ok()?
        .into_json()
        .ok()?;
    let b64 = dl_json.get("content")?.as_str()?;
    let decoded = base64_decode(b64)?;
    let raw = String::from_utf8(decoded).ok()?;
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return None;
    }
    Some((trimmed.to_string(), detect_lyrics_format(trimmed)))
}

fn try_fetch_lyrics_ovh(
    agent: &ureq::Agent,
    artist: &str,
    title: &str,
) -> Option<(String, String)> {
    let url = format!(
        "https://api.lyrics.ovh/v1/{}/{}",
        crate::accounts::percent_encode(&clean_lyrics_query(artist)),
        crate::accounts::percent_encode(&clean_lyrics_query(title))
    );
    let json: serde_json::Value = agent.get(&url).call().ok()?.into_json().ok()?;
    let lyrics = json.get("lyrics")?.as_str()?.trim();
    if lyrics.is_empty() {
        return None;
    }
    Some((lyrics.to_string(), "plain".to_string()))
}

fn find_tag_start(haystack: &str, tag: &str) -> Option<usize> {
    let needle = format!("<{tag}");
    let mut offset = 0usize;
    while let Some(idx) = haystack[offset..].find(&needle) {
        let abs = offset + idx;
        let next_char = haystack[abs + needle.len()..].chars().next();
        if matches!(next_char, Some(' ' | '>' | '\t' | '\n' | '\r')) {
            return Some(abs);
        }
        offset = abs + needle.len();
    }
    None
}

fn extract_xml_attr(tag: &str, attr: &str) -> Option<String> {
    let pattern_dq = format!("{attr}=\"");
    if let Some(idx) = tag.find(&pattern_dq) {
        let rest = &tag[idx + pattern_dq.len()..];
        let end = rest.find('"')?;
        return Some(rest[..end].to_string());
    }
    let pattern_sq = format!("{attr}='");
    if let Some(idx) = tag.find(&pattern_sq) {
        let rest = &tag[idx + pattern_sq.len()..];
        let end = rest.find('\'')?;
        return Some(rest[..end].to_string());
    }
    None
}

fn strip_xml_tags(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    let mut in_tag = false;
    for ch in input.chars() {
        match ch {
            '<' => in_tag = true,
            '>' => in_tag = false,
            _ if !in_tag => out.push(ch),
            _ => {}
        }
    }
    out
}

fn decode_xml_entities(input: &str) -> String {
    input
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&#39;", "'")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn clean_lyrics_query_strips_video_noise() {
        assert_eq!(clean_lyrics_query("Vamp Anthem (Official Video)"), "Vamp Anthem");
        assert_eq!(clean_lyrics_query("Sky [MV] (Lyrics)"), "Sky");
        assert_eq!(clean_lyrics_query("Track Name feat. Someone"), "Track Name");
    }

    #[test]
    fn normalize_lyricsplus_v2_builds_enhanced_lrc() {
        let json = serde_json::json!({
            "lyrics": [{
                "time": 1000,
                "text": "Hello world",
                "syllabus": [
                    { "time": 1000, "text": "Hello " },
                    { "time": 1500, "text": "world" }
                ]
            }]
        });
        let (raw, fmt) = normalize_lyricsplus_v2(&json).expect("normalized");
        assert_eq!(fmt, "lrc");
        assert!(raw.contains("[00:01.00]<00:01.00>Hello <00:01.50>world"));
    }

    #[test]
    fn base64_decode_handles_kugou_lrc() {
        let decoded = base64_decode("WzAwOjAxLjAwXUhlbGxv").expect("decoded");
        assert_eq!(String::from_utf8(decoded).unwrap(), "[00:01.00]Hello");
    }
}
