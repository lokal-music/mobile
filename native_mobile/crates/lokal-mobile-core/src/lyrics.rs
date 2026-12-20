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

/// Look up cached lyrics in SQLite; if missing and `allow_network == true` (opt-in),
/// query BetterLyrics TTML -> LyricsPlus -> LRCLIB and cache the result.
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
        let doc = if format == "ttml" {
            parse_ttml(&raw, &provider)
        } else {
            parse_lrc(&raw, &provider)
        };
        return Ok(Some(doc));
    }

    if !allow_network {
        return Ok(None);
    }

    let agent = ureq::AgentBuilder::new()
        .timeout_connect(Duration::from_secs(4))
        .timeout_read(Duration::from_secs(6))
        .user_agent("LokalNative/1.0.0")
        .build();

    // 1. BetterLyrics TTML
    if let Some((raw, fmt)) = try_fetch_better_lyrics(&agent, artist, title, album, duration_sec) {
        let doc = parse_auto(&raw, "betterlyrics");
        if !doc.lines.is_empty() || !doc.plain_text.is_empty() {
            let _ = db.put_cached_lyrics(&key, "betterlyrics", &fmt, &raw);
            return Ok(Some(doc));
        }
    }

    // 2. LyricsPlus
    if let Some((raw, fmt)) = try_fetch_lyrics_plus(&agent, artist, title, album, duration_sec) {
        let doc = parse_auto(&raw, "lyricsplus");
        if !doc.lines.is_empty() || !doc.plain_text.is_empty() {
            let _ = db.put_cached_lyrics(&key, "lyricsplus", &fmt, &raw);
            return Ok(Some(doc));
        }
    }

    // 3. LRCLIB
    if let Some((raw, fmt)) = try_fetch_lrclib(&agent, artist, title, album, duration_sec) {
        let doc = parse_lrc(&raw, "lrclib");
        if !doc.lines.is_empty() || !doc.plain_text.is_empty() {
            let _ = db.put_cached_lyrics(&key, "lrclib", &fmt, &raw);
            return Ok(Some(doc));
        }
    }

    Ok(None)
}

/// Fetch lyrics from a specific provider (`"auto"`, `"betterlyrics"`, `"lyricsplus"`, `"lrclib"`).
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
            let doc = if format == "ttml" {
                parse_ttml(&raw, &prov)
            } else {
                parse_lrc(&raw, &prov)
            };
            return Ok(Some(doc));
        }
    }

    let agent = ureq::AgentBuilder::new()
        .timeout_connect(Duration::from_secs(4))
        .timeout_read(Duration::from_secs(6))
        .user_agent("LokalNative/3.5.0")
        .build();

    let fetched = match wanted.as_str() {
        "betterlyrics" => try_fetch_better_lyrics(&agent, artist, title, album, duration_sec)
            .map(|(r, f)| ("betterlyrics", r, f)),
        "lyricsplus" => try_fetch_lyrics_plus(&agent, artist, title, album, duration_sec)
            .map(|(r, f)| ("lyricsplus", r, f)),
        "lrclib" => try_fetch_lrclib(&agent, artist, title, album, duration_sec)
            .map(|(r, f)| ("lrclib", r, f)),
        _ => try_fetch_better_lyrics(&agent, artist, title, album, duration_sec)
            .map(|(r, f)| ("betterlyrics", r, f))
            .or_else(|| {
                try_fetch_lyrics_plus(&agent, artist, title, album, duration_sec)
                    .map(|(r, f)| ("lyricsplus", r, f))
            })
            .or_else(|| {
                try_fetch_lrclib(&agent, artist, title, album, duration_sec)
                    .map(|(r, f)| ("lrclib", r, f))
            }),
    };

    if let Some((prov, raw, fmt)) = fetched {
        let doc = if fmt == "ttml" {
            parse_ttml(&raw, prov)
        } else {
            parse_lrc(&raw, prov)
        };
        if !doc.lines.is_empty() || !doc.plain_text.is_empty() {
            let _ = db.put_cached_lyrics(&key, prov, &fmt, &raw);
            return Ok(Some(doc));
        }
    }

    if let Some((prov, format, raw)) = existing {
        let doc = if format == "ttml" {
            parse_ttml(&raw, &prov)
        } else {
            parse_lrc(&raw, &prov)
        };
        return Ok(Some(doc));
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

fn try_fetch_better_lyrics(
    agent: &ureq::Agent,
    artist: &str,
    title: &str,
    album: Option<&str>,
    duration_sec: Option<u64>,
) -> Option<(String, String)> {
    let mut req = agent
        .get("https://lyrics-api.boidu.dev/getLyrics")
        .query("s", title)
        .query("a", artist);
    if let Some(alb) = album.filter(|a| !a.trim().is_empty()) {
        req = req.query("al", alb);
    }
    if let Some(dur) = duration_sec.filter(|&d| d > 0) {
        req = req.query("d", &dur.to_string());
    }
    let resp = req.call().ok()?;
    let json: serde_json::Value = resp.into_json().ok()?;
    if let Some(ttml) = json.get("ttml").and_then(|v| v.as_str()).filter(|s| !s.is_empty()) {
        return Some((ttml.to_string(), "ttml".to_string()));
    }
    None
}

fn try_fetch_lyrics_plus(
    agent: &ureq::Agent,
    artist: &str,
    title: &str,
    album: Option<&str>,
    duration_sec: Option<u64>,
) -> Option<(String, String)> {
    let mut req = agent
        .get("https://lyricsplus.prjktla.workers.dev/v2/lyrics/get")
        .query("title", title)
        .query("artist", artist);
    if let Some(alb) = album.filter(|a| !a.trim().is_empty()) {
        req = req.query("album", alb);
    }
    if let Some(dur) = duration_sec.filter(|&d| d > 0) {
        req = req.query("duration", &dur.to_string());
    }
    let resp = req.call().ok()?;
    let json: serde_json::Value = resp.into_json().ok()?;
    if let Some(ttml) = json.get("ttml").and_then(|v| v.as_str()).filter(|s| !s.is_empty()) {
        return Some((ttml.to_string(), "ttml".to_string()));
    }
    if let Some(lrc) = json
        .get("lrc")
        .or_else(|| json.get("syncedLyrics"))
        .and_then(|v| v.as_str())
        .filter(|s| !s.is_empty())
    {
        return Some((lrc.to_string(), "lrc".to_string()));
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
    let mut req = agent
        .get("https://lrclib.net/api/get")
        .query("artist_name", artist)
        .query("track_name", title);
    if let Some(alb) = album.filter(|a| !a.trim().is_empty()) {
        req = req.query("album_name", alb);
    }
    if let Some(dur) = duration_sec.filter(|&d| d > 0) {
        req = req.query("duration", &dur.to_string());
    }
    let resp = req.call().ok()?;
    let json: serde_json::Value = resp.into_json().ok()?;
    if let Some(synced) = json
        .get("syncedLyrics")
        .and_then(|v| v.as_str())
        .filter(|s| !s.trim().is_empty())
    {
        return Some((synced.to_string(), "lrc".to_string()));
    }
    if let Some(plain) = json
        .get("plainLyrics")
        .and_then(|v| v.as_str())
        .filter(|s| !s.trim().is_empty())
    {
        return Some((plain.to_string(), "plain".to_string()));
    }
    None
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
