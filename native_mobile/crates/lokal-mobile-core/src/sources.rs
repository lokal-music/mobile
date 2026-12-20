use chrono::Utc;
use parking_lot::Mutex;
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use std::collections::{HashMap, HashSet, VecDeque};
use std::sync::OnceLock;
use std::time::Duration;
use uuid::Uuid;

use crate::accounts::{base64_encode, hmac_sha256_hex, md5_hex, percent_encode};
use crate::db::{HttpAddonRecord, LibraryDb, NetworkServerRecord, TrackInput};

const KOUZU_HOST: &str = "data.kouzu.in";
const MONOCHROME_HOST: &str = "apiv2.monochrome.st";
const MONOCHROME_BASE: &str = "/default";
const SOUNDCLOUD_API_HOST: &str = "api-v2.soundcloud.com";
const YTM_SONGS_FILTER: &str = "EgWKAQIIAWoKEAkQChAFEAMQBA==";
const RADIO_BROWSER_BASE: &str = "https://de1.api.radio-browser.info/json/stations/search";

static SC_CLIENT_ID_CACHE: OnceLock<Mutex<Option<String>>> = OnceLock::new();

fn sc_cache() -> &'static Mutex<Option<String>> {
    SC_CLIENT_ID_CACHE.get_or_init(|| Mutex::new(None))
}

fn agent() -> ureq::Agent {
    ureq::AgentBuilder::new()
        .timeout_connect(Duration::from_secs(10))
        .timeout_read(Duration::from_secs(20))
        .timeout_write(Duration::from_secs(10))
        .build()
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct OnlineTrack {
    pub id: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub duration_ms: i64,
    pub artwork_url: Option<String>,
    pub stream_url: String,
    pub headers: HashMap<String, String>,
    pub source_id: String,
    pub source_name: String,
    pub codec: String,
    pub quality: String,
    #[serde(default)]
    pub needs_stream_resolve: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct OnlineSourceConfig {
    pub kouzu_enabled: bool,
    pub kouzu_has_key: bool,
    pub monochrome_enabled: bool,
    pub soundcloud_enabled: bool,
    pub ytm_catalogue_enabled: bool,
    pub global_catalogue: String,
    pub source_priority: Vec<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RadioStation {
    pub id: String,
    pub name: String,
    pub url: String,
    pub codec: String,
    pub bitrate_kbps: u32,
    pub country: String,
    pub tags: String,
    pub favicon: Option<String>,
}

const DEFAULT_PRIORITY: &[&str] = &["kouzu", "monochrome", "soundcloud", "ytm"];

pub fn sources_get_config(db: &LibraryDb) -> Result<OnlineSourceConfig, String> {
    let get = |k: &str| db.get_setting(k).ok().flatten().unwrap_or_default();
    let kouzu_key = get("kouzu_api_key");
    let raw_prio = get("source_priority");
    let mut priority: Vec<String> = if raw_prio.trim().is_empty() {
        DEFAULT_PRIORITY.iter().map(|s| (*s).to_string()).collect()
    } else {
        raw_prio
            .split(',')
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .collect()
    };
    for d in DEFAULT_PRIORITY {
        if !priority.iter().any(|p| p == d) {
            priority.push((*d).to_string());
        }
    }
    let global_cat = get("global_catalogue");
    Ok(OnlineSourceConfig {
        kouzu_enabled: get("kouzu_enabled") == "true",
        kouzu_has_key: !kouzu_key.is_empty(),
        monochrome_enabled: get("monochrome_enabled") == "true",
        soundcloud_enabled: get("soundcloud_enabled") != "false",
        ytm_catalogue_enabled: get("ytm_catalogue_enabled") != "false",
        global_catalogue: if global_cat.is_empty() {
            "ytm".to_string()
        } else {
            global_cat
        },
        source_priority: priority,
    })
}

pub fn sources_update_config(db: &LibraryDb, payload: &Value) -> Result<OnlineSourceConfig, String> {
    for (field, key) in [
        ("kouzu_enabled", "kouzu_enabled"),
        ("monochrome_enabled", "monochrome_enabled"),
        ("soundcloud_enabled", "soundcloud_enabled"),
        ("ytm_catalogue_enabled", "ytm_catalogue_enabled"),
    ] {
        if let Some(v) = payload.get(field).and_then(|x| x.as_bool()) {
            db.set_setting(key, if v { "true" } else { "false" })?;
        }
    }
    if let Some(cat) = payload.get("global_catalogue").and_then(|x| x.as_str()) {
        db.set_setting("global_catalogue", cat.trim())?;
    }
    if let Some(arr) = payload.get("source_priority").and_then(|x| x.as_array()) {
        let joined: Vec<String> = arr
            .iter()
            .filter_map(|v| v.as_str().map(|s| s.trim().to_string()))
            .filter(|s| !s.is_empty())
            .collect();
        if !joined.is_empty() {
            db.set_setting("source_priority", &joined.join(","))?;
        }
    }
    sources_get_config(db)
}

// --- Kouzu (Muzo Data) ---

pub fn normalize_kouzu_key(raw: &str) -> Result<String, String> {
    let mut trimmed = raw.trim().to_string();
    if trimmed.len() >= 7 && trimmed[..7].eq_ignore_ascii_case("bearer ") {
        trimmed = trimmed[7..].trim().to_string();
    }
    if trimmed.is_empty() {
        return Err("API key cannot be empty.".to_string());
    }
    if trimmed.len() > 512 || trimmed.chars().any(|c| c.is_whitespace()) {
        return Err("Invalid Kouzu API key format.".to_string());
    }
    Ok(trimmed)
}

pub fn kouzu_set_key(db: &LibraryDb, raw_key: &str) -> Result<Value, String> {
    if raw_key.trim().is_empty() {
        db.delete_setting("kouzu_api_key")?;
        db.set_setting("kouzu_enabled", "false")?;
        return Ok(json!({ "has_key": false }));
    }
    let clean = normalize_kouzu_key(raw_key)?;
    db.set_setting("kouzu_api_key", &clean)?;
    db.set_setting("kouzu_enabled", "true")?;
    Ok(json!({ "has_key": true, "enabled": true }))
}

pub fn kouzu_check_usage(db: &LibraryDb) -> Result<Value, String> {
    let key = db
        .get_setting("kouzu_api_key")?
        .filter(|s| !s.is_empty())
        .ok_or_else(|| "Kouzu API key is not configured.".to_string())?;
    let resp = agent()
        .get(&format!("https://{KOUZU_HOST}/api/v1/usage"))
        .set("Authorization", &format!("Bearer {key}"))
        .call()
        .map_err(|e| match e {
            ureq::Error::Status(401 | 403, _) => {
                "Your Kouzu API key was rejected. Update it in Online Sources.".to_string()
            }
            ureq::Error::Status(code, _) => format!("Kouzu usage check failed (HTTP {code})."),
            other => format!("Could not reach Kouzu: {other}"),
        })?;
    resp.into_json()
        .map_err(|e| format!("Invalid Kouzu usage JSON: {e}"))
}

pub fn kouzu_search(db: &LibraryDb, query: &str, limit: usize) -> Result<Vec<OnlineTrack>, String> {
    let key = db
        .get_setting("kouzu_api_key")?
        .filter(|s| !s.is_empty())
        .ok_or_else(|| "Kouzu (Muzo Data) requires an API key in Online Sources.".to_string())?;
    let ytm_hits = ytm_guest_search(query, limit)?;
    let ids: Vec<String> = ytm_hits.iter().map(|t| t.id.clone()).take(20).collect();
    if !ids.is_empty() {
        let joined = ids.join(",");
        let _ = std::thread::spawn(move || {
            let _ = agent()
                .get(&format!("https://{KOUZU_HOST}/api/v1/stream/add?id={joined}"))
                .call();
        });
    }
    let mut headers = HashMap::new();
    headers.insert("Authorization".to_string(), format!("Bearer {key}"));
    Ok(ytm_hits
        .into_iter()
        .map(|mut t| {
            let vid = t.id.clone();
            t.stream_url = format!(
                "https://{KOUZU_HOST}/api/v1/stream/lossless?id={}",
                percent_encode(&vid)
            );
            t.headers = headers.clone();
            t.source_id = "kouzu".to_string();
            t.source_name = "Kouzu".to_string();
            t.codec = "FLAC".to_string();
            t.quality = "LOSSLESS".to_string();
            t.needs_stream_resolve = false;
            t
        })
        .collect())
}

// --- Monochrome ---

pub fn monochrome_search(query: &str, limit: usize) -> Result<Vec<OnlineTrack>, String> {
    let text = query.trim();
    if text.is_empty() {
        return Ok(vec![]);
    }
    let safe_limit = limit.clamp(1, 50);
    let url = format!(
        "https://{MONOCHROME_HOST}{MONOCHROME_BASE}/search/tracks?q={}&limit={safe_limit}",
        percent_encode(text)
    );
    let call_once = || {
        agent().get(&url).set("Accept", "application/json").call().map_err(|e| match e {
            ureq::Error::Status(401, _) => {
                "Monochrome now requires Cloudflare Turnstile verification on monochrome.st and blocks third-party streaming and downloads.".to_string()
            }
            ureq::Error::Status(code, _) => format!("Monochrome HTTP {code}"),
            other => format!("Monochrome error: {other}"),
        })
    };
    let resp = match call_once() {
        Ok(r) => r,
        Err(msg) if msg.contains("HTTP 5") || msg.contains("429") => {
            std::thread::sleep(Duration::from_millis(350));
            call_once()?
        }
        Err(msg) => return Err(msg),
    };
    let val: Value = resp
        .into_json()
        .map_err(|e| format!("Invalid Monochrome JSON: {e}"))?;
    let rows = val
        .get("tracks")
        .and_then(|v| v.as_array())
        .ok_or_else(|| "Monochrome returned an unsupported catalogue response.".to_string())?;
    let mut out = Vec::new();
    let mut seen = HashSet::new();
    for entry in rows.iter().take(safe_limit) {
        let id = entry
            .get("trackId")
            .or_else(|| entry.get("id"))
            .and_then(|v| match v {
                Value::String(s) => Some(s.clone()),
                Value::Number(n) => Some(n.to_string()),
                _ => None,
            })
            .unwrap_or_default();
        if id.len() < 15 || !id.chars().all(|c| c.is_ascii_digit()) {
            continue;
        }
        if entry.get("playable").and_then(|v| v.as_bool()) == Some(false) || !seen.insert(id.clone())
        {
            continue;
        }
        let title = match entry.get("title").and_then(|v| v.as_str()) {
            Some(t) if !t.trim().is_empty() => t.trim().to_string(),
            _ => continue,
        };
        let artist = entry
            .get("artistNames")
            .and_then(|v| v.as_array())
            .map(|a| {
                a.iter()
                    .filter_map(|x| x.as_str())
                    .map(str::trim)
                    .filter(|s| !s.is_empty())
                    .take(8)
                    .collect::<Vec<_>>()
                    .join(", ")
            })
            .filter(|s| !s.is_empty())
            .or_else(|| {
                entry.get("artists").and_then(|v| v.as_array()).map(|a| {
                    a.iter()
                        .filter_map(|x| x.get("name").and_then(|n| n.as_str()))
                        .take(8)
                        .collect::<Vec<_>>()
                        .join(", ")
                })
            })
            .unwrap_or_else(|| "Artist not supplied".to_string());
        let album = entry
            .get("albumTitle")
            .or_else(|| entry.get("releaseTitle"))
            .or_else(|| entry.get("album"))
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .to_string();
        let dur_ms = entry
            .get("duration")
            .and_then(|v| v.as_f64())
            .map(|d| if d > 1000.0 { d as i64 } else { (d * 1000.0) as i64 })
            .unwrap_or(0);
        let artwork = entry
            .get("artwork")
            .or_else(|| entry.get("cover"))
            .and_then(|v| v.as_str())
            .filter(|s| s.starts_with("https://"))
            .map(|s| s.to_string());
        out.push(OnlineTrack {
            id: id.clone(),
            title,
            artist,
            album,
            duration_ms: dur_ms,
            artwork_url: artwork,
            stream_url: format!("https://{MONOCHROME_HOST}{MONOCHROME_BASE}/track/{id}"),
            headers: HashMap::new(),
            source_id: "monochrome".to_string(),
            source_name: "Monochrome".to_string(),
            codec: "FLAC".to_string(),
            quality: "LOSSLESS".to_string(),
            needs_stream_resolve: false,
        });
    }
    Ok(out)
}

// --- SoundCloud ---

pub fn soundcloud_extract_client_id(content: &str) -> Option<String> {
    for needle in ["client_id:\"", "\"client_id\":\"", "clientId:\""] {
        let mut start = 0;
        while let Some(pos) = content[start..].find(needle) {
            let val_start = start + pos + needle.len();
            if val_start + 32 <= content.len() {
                let candidate = &content[val_start..val_start + 32];
                if candidate.chars().all(|c| c.is_ascii_alphanumeric()) {
                    return Some(candidate.to_string());
                }
            }
            start = val_start;
        }
    }
    None
}

pub fn soundcloud_upgrade_artwork(raw: Option<&str>) -> Option<String> {
    let url = raw?.trim();
    if !url.starts_with("https://") {
        return None;
    }
    Some(
        url.replace("-large.", "-t500x500.")
            .replace("-small.", "-t500x500.")
            .replace("-t120x120.", "-t500x500.")
            .replace("-t200x200.", "-t500x500."),
    )
}

fn soundcloud_client_id(fresh: bool) -> Result<String, String> {
    if !fresh && let Some(cached) = sc_cache().lock().clone() {
        return Ok(cached);
    }
    let html = agent()
        .get("https://soundcloud.com/")
        .call()
        .map_err(|e| format!("SoundCloud unavailable: {e}"))?
        .into_string()
        .map_err(|e| format!("SoundCloud HTML error: {e}"))?;
    if let Some(id) = soundcloud_extract_client_id(&html) {
        *sc_cache().lock() = Some(id.clone());
        return Ok(id);
    }
    let mut assets = Vec::new();
    let prefix = "https://a-v2.sndcdn.com/assets/";
    let mut idx = 0;
    while let Some(pos) = html[idx..].find(prefix) {
        let s = idx + pos;
        let rest = &html[s..];
        let end = rest.find('"').or_else(|| rest.find('\'')).unwrap_or(0);
        if end > prefix.len() && rest[..end].ends_with(".js") {
            let u = rest[..end].to_string();
            if !assets.contains(&u) {
                assets.push(u);
            }
        }
        idx = s + prefix.len();
    }
    for asset in assets.into_iter().rev().take(12) {
        if let Ok(resp) = agent().get(&asset).set("Range", "bytes=0-65535").call()
            && let Ok(js) = resp.into_string()
            && let Some(id) = soundcloud_extract_client_id(&js)
        {
            *sc_cache().lock() = Some(id.clone());
            return Ok(id);
        }
    }
    Err("SoundCloud public search is currently unavailable.".to_string())
}

pub fn soundcloud_search(query: &str, limit: usize) -> Result<Vec<OnlineTrack>, String> {
    let text = query.trim();
    if text.is_empty() {
        return Ok(vec![]);
    }
    let safe_limit = limit.clamp(1, 30);
    let mut last_err = String::new();
    for attempt in 0..2 {
        let cid = soundcloud_client_id(attempt == 1)?;
        let url = format!(
            "https://{SOUNDCLOUD_API_HOST}/search/tracks?q={}&limit={safe_limit}&client_id={}",
            percent_encode(text),
            percent_encode(&cid)
        );
        match agent().get(&url).set("Accept", "application/json").call() {
            Ok(resp) => {
                let val: Value = resp
                    .into_json()
                    .map_err(|e| format!("SoundCloud JSON error: {e}"))?;
                let col = val
                    .get("collection")
                    .and_then(|v| v.as_array())
                    .cloned()
                    .unwrap_or_default();
                let mut out = Vec::new();
                for rec in col.iter().take(safe_limit) {
                    if rec.get("access").and_then(|v| v.as_str()) == Some("preview")
                        || rec
                            .get("policy")
                            .and_then(|v| v.as_str())
                            .map(|s| s.eq_ignore_ascii_case("SNIP"))
                            .unwrap_or(false)
                    {
                        continue;
                    }
                    let id = rec
                        .get("id")
                        .and_then(|v| v.as_u64())
                        .map(|n| n.to_string())
                        .unwrap_or_default();
                    let title = match rec.get("title").and_then(|v| v.as_str()) {
                        Some(t) if !t.trim().is_empty() => t.trim().to_string(),
                        _ => continue,
                    };
                    if id.is_empty() {
                        continue;
                    }
                    let artist = rec
                        .get("user")
                        .and_then(|u| u.get("username"))
                        .and_then(|v| v.as_str())
                        .unwrap_or("SoundCloud Artist")
                        .to_string();
                    let dur_ms = rec.get("duration").and_then(|v| v.as_i64()).unwrap_or(0);
                    let art = soundcloud_upgrade_artwork(
                        rec.get("artwork_url")
                            .and_then(|v| v.as_str())
                            .or_else(|| {
                                rec.get("user")
                                    .and_then(|u| u.get("avatar_url"))
                                    .and_then(|v| v.as_str())
                            }),
                    );
                    let transcodings = rec
                        .get("media")
                        .and_then(|m| m.get("transcodings"))
                        .and_then(|t| t.as_array());
                    let best_trans = transcodings.and_then(|arr| {
                        arr.iter()
                            .find(|t| {
                                t.get("format")
                                    .and_then(|f| f.get("protocol"))
                                    .and_then(|p| p.as_str())
                                    == Some("progressive")
                            })
                            .or_else(|| {
                                arr.iter().find(|t| {
                                    t.get("format")
                                        .and_then(|f| f.get("protocol"))
                                        .and_then(|p| p.as_str())
                                        == Some("hls")
                                })
                            })
                    });
                    let trans_url = match best_trans
                        .and_then(|t| t.get("url"))
                        .and_then(|u| u.as_str())
                    {
                        Some(u) if u.starts_with("https://") => u.to_string(),
                        _ => continue,
                    };
                    out.push(OnlineTrack {
                        id,
                        title,
                        artist,
                        album: String::new(),
                        duration_ms: dur_ms,
                        artwork_url: art,
                        stream_url: trans_url,
                        headers: HashMap::new(),
                        source_id: "soundcloud".to_string(),
                        source_name: "SoundCloud".to_string(),
                        codec: "AAC/MP3".to_string(),
                        quality: "STANDARD".to_string(),
                        needs_stream_resolve: true,
                    });
                }
                return Ok(out);
            }
            Err(ureq::Error::Status(401 | 403, _)) => {
                *sc_cache().lock() = None;
                last_err = "SoundCloud refused the public client key.".to_string();
            }
            Err(e) => return Err(format!("SoundCloud search failed: {e}")),
        }
    }
    Err(last_err)
}

pub fn soundcloud_resolve_stream(transcoding_url: &str) -> Result<String, String> {
    if !transcoding_url.starts_with("https://api-v2.soundcloud.com/") {
        return Err("Invalid SoundCloud transcoding URL.".to_string());
    }
    let cid = soundcloud_client_id(false)?;
    let sep = if transcoding_url.contains('?') { '&' } else { '?' };
    let url = format!("{transcoding_url}{sep}client_id={}", percent_encode(&cid));
    let val: Value = agent()
        .get(&url)
        .call()
        .map_err(|e| format!("SoundCloud stream resolve failed: {e}"))?
        .into_json()
        .map_err(|e| format!("Invalid SoundCloud resolve JSON: {e}"))?;
    val.get("url")
        .and_then(|v| v.as_str())
        .filter(|s| s.starts_with("https://"))
        .map(|s| s.to_string())
        .ok_or_else(|| "SoundCloud did not return a playable URL.".to_string())
}

// --- YouTube Music Guest Catalogue ---

pub fn ytm_guest_search(query: &str, limit: usize) -> Result<Vec<OnlineTrack>, String> {
    let text = query.trim();
    if text.is_empty() {
        return Ok(vec![]);
    }
    let payload = json!({
        "context": {
            "client": {
                "clientName": "WEB_REMIX",
                "clientVersion": "1.20250101.01.00",
                "hl": "en",
                "gl": "US"
            }
        },
        "query": text,
        "params": YTM_SONGS_FILTER
    });
    let resp = agent()
        .post("https://music.youtube.com/youtubei/v1/search?prettyPrint=false")
        .set("Origin", "https://music.youtube.com")
        .set("X-YouTube-Client-Name", "67")
        .set("X-YouTube-Client-Version", "1.20250101.01.00")
        .send_json(payload)
        .map_err(|e| format!("YouTube Music catalogue error: {e}"))?;
    let root: Value = resp
        .into_json()
        .map_err(|e| format!("Invalid YouTube Music JSON: {e}"))?;
    let mut out = Vec::new();
    let mut seen = HashSet::new();
    collect_ytm_items(&root, limit.clamp(1, 30), &mut seen, &mut out, 0);
    Ok(out)
}

fn collect_ytm_items(
    node: &Value,
    limit: usize,
    seen: &mut HashSet<String>,
    out: &mut Vec<OnlineTrack>,
    depth: usize,
) {
    if depth > 40 || out.len() >= limit {
        return;
    }
    match node {
        Value::Object(map) => {
            if let Some(row) = map.get("musicResponsiveListItemRenderer")
                && let Some(track) = parse_ytm_row(row)
                && seen.insert(track.id.clone())
            {
                out.push(track);
                if out.len() >= limit {
                    return;
                }
            }
            for v in map.values() {
                collect_ytm_items(v, limit, seen, out, depth + 1);
            }
        }
        Value::Array(arr) => {
            for v in arr {
                collect_ytm_items(v, limit, seen, out, depth + 1);
            }
        }
        _ => {}
    }
}

fn runs_text(val: Option<&Value>) -> String {
    val.and_then(|v| v.get("runs"))
        .and_then(|r| r.as_array())
        .map(|arr| {
            arr.iter()
                .filter_map(|x| x.get("text").and_then(|t| t.as_str()))
                .collect::<String>()
        })
        .unwrap_or_default()
}

fn parse_ytm_row(row: &Value) -> Option<OnlineTrack> {
    let vid = row
        .pointer("/playlistItemData/videoId")
        .or_else(|| row.pointer("/navigationEndpoint/watchEndpoint/videoId"))
        .or_else(|| {
            row.pointer("/flexColumns/0/musicResponsiveListItemFlexColumnRenderer/text/runs/0/navigationEndpoint/watchEndpoint/videoId")
        })
        .and_then(|v| v.as_str())?
        .to_string();
    if vid.len() != 11 {
        return None;
    }
    let title = runs_text(
        row.pointer("/flexColumns/0/musicResponsiveListItemFlexColumnRenderer/text"),
    )
    .trim()
    .to_string();
    if title.is_empty() {
        return None;
    }
    let meta = runs_text(
        row.pointer("/flexColumns/1/musicResponsiveListItemFlexColumnRenderer/text"),
    );
    let parts: Vec<&str> = meta.split(" • ").map(str::trim).collect();
    let artist = parts
        .first()
        .copied()
        .filter(|s| !s.is_empty())
        .unwrap_or("Unknown Artist")
        .to_string();
    let album = if parts.len() >= 3 {
        parts[1].to_string()
    } else {
        String::new()
    };
    let dur_ms = parts
        .last()
        .and_then(|s| parse_mm_ss(s))
        .unwrap_or(0);
    let thumb = row
        .pointer("/thumbnail/musicThumbnailRenderer/thumbnail/thumbnails")
        .and_then(|v| v.as_array())
        .and_then(|arr| arr.last())
        .and_then(|t| t.get("url"))
        .and_then(|u| u.as_str())
        .filter(|u| u.starts_with("https://"))
        .map(|s| s.to_string());
    Some(OnlineTrack {
        id: vid.clone(),
        title,
        artist,
        album,
        duration_ms: dur_ms,
        artwork_url: thumb,
        stream_url: format!("https://music.youtube.com/watch?v={vid}"),
        headers: HashMap::new(),
        source_id: "ytm".to_string(),
        source_name: "YouTube Music".to_string(),
        codec: "OPUS".to_string(),
        quality: "HIGH".to_string(),
        needs_stream_resolve: true,
    })
}

fn parse_mm_ss(s: &str) -> Option<i64> {
    let segs: Vec<i64> = s.split(':').map(|p| p.parse::<i64>().ok()).collect::<Option<_>>()?;
    match segs.as_slice() {
        [m, sec] => Some((m * 60 + sec) * 1000),
        [h, m, sec] => Some((h * 3600 + m * 60 + sec) * 1000),
        _ => None,
    }
}

// --- HTTP Music Add-ons (HTTPS manifest.json protocol) ---

fn sign_addon_headers(signing_key: &str, method: &str, path: &str) -> Vec<(String, String)> {
    if signing_key.is_empty() {
        return vec![];
    }
    let ts = Utc::now().timestamp().to_string();
    let sig = hmac_sha256_hex(
        signing_key.as_bytes(),
        format!("{method}\n{path}\n{ts}").as_bytes(),
    );
    vec![
        ("X-Timestamp".to_string(), ts),
        ("X-Signature".to_string(), sig),
    ]
}

pub fn http_addon_add(
    db: &LibraryDb,
    raw_url: &str,
    signing_key: &str,
) -> Result<HttpAddonRecord, String> {
    let trimmed = raw_url.trim();
    if !trimmed.starts_with("https://") {
        return Err("HTTP add-on URL must start with https://".to_string());
    }
    let clean = trimmed.trim_end_matches('/');
    let (manifest_url, endpoint) = if clean.ends_with("/manifest.json") {
        (clean.to_string(), clean.trim_end_matches("/manifest.json").to_string())
    } else {
        (format!("{clean}/manifest.json"), clean.to_string())
    };
    let path_part = manifest_url
        .split_once("://")
        .and_then(|(_, rest)| rest.find('/').map(|i| &rest[i..]))
        .unwrap_or("/manifest.json");
    let mut req = agent().get(&manifest_url).set("Accept", "application/json");
    for (k, v) in sign_addon_headers(signing_key.trim(), "GET", path_part) {
        req = req.set(&k, &v);
    }
    let resp = req
        .call()
        .map_err(|e| format!("Could not verify add-on manifest: {e}"))?;
    let manifest: Value = resp
        .into_json()
        .map_err(|e| format!("Add-on manifest did not return valid JSON: {e}"))?;
    let label = manifest
        .get("name")
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty() && !s.contains("://"))
        .unwrap_or("HTTP Source")
        .to_string();
    let addon = HttpAddonRecord {
        id: Uuid::new_v4().to_string()[..8].to_string(),
        label,
        endpoint,
        manifest_url: Some(manifest_url),
        signing_key: signing_key.trim().to_string(),
        enabled: true,
        created_at: Utc::now().timestamp_millis(),
    };
    db.upsert_http_addon(&addon)?;
    Ok(addon)
}

pub fn http_addons_search(
    db: &LibraryDb,
    query: &str,
    limit: usize,
) -> Result<Vec<OnlineTrack>, String> {
    let text = query.trim();
    if text.is_empty() {
        return Ok(vec![]);
    }
    let addons = db.list_http_addons()?;
    let mut out = Vec::new();
    for addon in addons.into_iter().filter(|a| a.enabled) {
        let search_path = format!("/search?q={}&limit={}", percent_encode(text), limit.clamp(1, 25));
        let url = format!("{}{search_path}", addon.endpoint.trim_end_matches('/'));
        let mut req = agent().get(&url).set("Accept", "application/json");
        for (k, v) in sign_addon_headers(&addon.signing_key, "GET", "/search") {
            req = req.set(&k, &v);
        }
        let Ok(resp) = req.call() else { continue };
        let Ok(val) = resp.into_json::<Value>() else { continue };
        let items = val
            .get("tracks")
            .or_else(|| val.get("results"))
            .or_else(|| val.get("items"))
            .and_then(|v| v.as_array())
            .cloned()
            .unwrap_or_default();
        for item in items.into_iter().take(limit) {
            let id = match item.get("id").and_then(|v| v.as_str()) {
                Some(s) if !s.is_empty() => s.to_string(),
                _ => continue,
            };
            let title = match item.get("title").and_then(|v| v.as_str()) {
                Some(s) if !s.is_empty() => s.to_string(),
                _ => continue,
            };
            let artist = item
                .get("artist")
                .and_then(|v| v.as_str())
                .unwrap_or("Unknown Artist")
                .to_string();
            let album = item
                .get("album")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string();
            let dur_ms = item
                .get("duration_ms")
                .or_else(|| item.get("durationMs"))
                .and_then(|v| v.as_i64())
                .unwrap_or_else(|| {
                    item.get("duration")
                        .and_then(|v| v.as_i64())
                        .map(|d| if d > 1000 { d } else { d * 1000 })
                        .unwrap_or(0)
                });
            let artwork = item
                .get("artwork")
                .or_else(|| item.get("cover"))
                .and_then(|v| v.as_str())
                .filter(|s| s.starts_with("https://"))
                .map(|s| s.to_string());
            let stream_url = item
                .get("streamUrl")
                .or_else(|| item.get("stream_url"))
                .and_then(|v| v.as_str())
                .filter(|s| s.starts_with("https://"))
                .map(|s| s.to_string())
                .unwrap_or_else(|| {
                    format!(
                        "{}/stream/{}",
                        addon.endpoint.trim_end_matches('/'),
                        percent_encode(&id)
                    )
                });
            out.push(OnlineTrack {
                id,
                title,
                artist,
                album,
                duration_ms: dur_ms,
                artwork_url: artwork,
                stream_url,
                headers: HashMap::new(),
                source_id: format!("http:{}", addon.id),
                source_name: addon.label.clone(),
                codec: item
                    .get("codec")
                    .and_then(|v| v.as_str())
                    .unwrap_or("FLAC")
                    .to_string(),
                quality: item
                    .get("quality")
                    .and_then(|v| v.as_str())
                    .unwrap_or("LOSSLESS")
                    .to_string(),
                needs_stream_resolve: false,
            });
        }
    }
    Ok(out)
}

// --- Unified Online Search ---

pub fn online_search_all(
    db: &LibraryDb,
    query: &str,
    limit_per_source: usize,
    source_filter: Option<&str>,
) -> Result<Value, String> {
    let cfg = sources_get_config(db)?;
    let lim = limit_per_source.clamp(1, 25);
    let mut results: Vec<OnlineTrack> = Vec::new();
    let mut errors: HashMap<String, String> = HashMap::new();

    for source_id in &cfg.source_priority {
        if let Some(filter) = source_filter
            && !filter.is_empty()
            && filter != "all"
            && filter != source_id
        {
            continue;
        }
        match source_id.as_str() {
            "kouzu" if cfg.kouzu_enabled && cfg.kouzu_has_key => {
                match kouzu_search(db, query, lim) {
                    Ok(mut v) => results.append(&mut v),
                    Err(e) => {
                        errors.insert("kouzu".to_string(), e);
                    }
                }
            }
            "monochrome" if cfg.monochrome_enabled => match monochrome_search(query, lim) {
                Ok(mut v) => results.append(&mut v),
                Err(e) => {
                    errors.insert("monochrome".to_string(), e);
                }
            },
            "soundcloud" if cfg.soundcloud_enabled => match soundcloud_search(query, lim) {
                Ok(mut v) => results.append(&mut v),
                Err(e) => {
                    errors.insert("soundcloud".to_string(), e);
                }
            },
            "ytm" if cfg.ytm_catalogue_enabled => match ytm_guest_search(query, lim) {
                Ok(mut v) => results.append(&mut v),
                Err(e) => {
                    errors.insert("ytm".to_string(), e);
                }
            },
            _ => {}
        }
    }
    if source_filter.is_none() || source_filter == Some("all") || source_filter == Some("http") {
        match http_addons_search(db, query, lim) {
            Ok(mut v) => results.append(&mut v),
            Err(e) => {
                errors.insert("http_addons".to_string(), e);
            }
        }
    }
    Ok(json!({ "tracks": results, "errors": errors }))
}

// --- Network Music Servers (Subsonic / Jellyfin / WebDAV) ---

pub fn build_subsonic_token(password: &str, salt_opt: Option<&str>) -> String {
    let salt = salt_opt
        .map(|s| s.to_string())
        .unwrap_or_else(|| Uuid::new_v4().simple().to_string()[..10].to_string());
    let digest = md5_hex(format!("{password}{salt}").as_bytes());
    format!("{salt}:{digest}")
}

fn subsonic_params(server: &NetworkServerRecord) -> Result<(String, String), String> {
    let (salt, token) = server
        .token
        .split_once(':')
        .ok_or_else(|| format!("Server '{}' has no stored credentials", server.label))?;
    Ok((salt.to_string(), token.to_string()))
}

fn subsonic_url(server: &NetworkServerRecord, method: &str, extra: &str) -> Result<String, String> {
    let (salt, token) = subsonic_params(server)?;
    let base = server.base_url.trim_end_matches('/');
    let sep = if extra.is_empty() { "" } else { "&" };
    Ok(format!(
        "{base}/rest/{method}.view?u={}&t={token}&s={salt}&v=1.16.1&c=lokal&f=json{sep}{extra}",
        percent_encode(&server.username)
    ))
}

fn jellyfin_auth_header(token_opt: Option<&str>) -> String {
    let base = "MediaBrowser Client=\"Lokal\", Device=\"LokalNative\", DeviceId=\"lokal-native-0001\", Version=\"3.1.0\"";
    match token_opt {
        Some(t) if !t.is_empty() => format!("{base}, Token=\"{t}\""),
        _ => base.to_string(),
    }
}

pub fn network_server_save(
    db: &LibraryDb,
    id_opt: Option<&str>,
    label: &str,
    protocol: &str,
    base_url: &str,
    username: &str,
    password: &str,
) -> Result<NetworkServerRecord, String> {
    let proto = protocol.trim().to_lowercase();
    if !matches!(proto.as_str(), "subsonic" | "jellyfin" | "webdav") {
        return Err("Supported protocols: subsonic, jellyfin, webdav".to_string());
    }
    let clean_url = base_url.trim().trim_end_matches('/').to_string();
    if !clean_url.starts_with("http://") && !clean_url.starts_with("https://") {
        return Err("Server URL must start with http:// or https://".to_string());
    }
    let existing = id_opt.and_then(|id| db.get_network_server(id).ok().flatten());
    let token = if password.is_empty() {
        existing.as_ref().map(|e| e.token.clone()).unwrap_or_default()
    } else {
        match proto.as_str() {
            "subsonic" => build_subsonic_token(password, None),
            "webdav" => base64_encode(format!("{username}:{password}").as_bytes()),
            "jellyfin" => {
                let auth_url = format!("{clean_url}/Users/AuthenticateByName");
                let resp = agent()
                    .post(&auth_url)
                    .set("X-Emby-Authorization", &jellyfin_auth_header(None))
                    .set("Content-Type", "application/json")
                    .send_json(json!({ "Username": username, "Pw": password }))
                    .map_err(|e| format!("Jellyfin login failed: {e}"))?;
                let val: Value = resp
                    .into_json()
                    .map_err(|e| format!("Invalid Jellyfin auth JSON: {e}"))?;
                let tok = val
                    .get("AccessToken")
                    .and_then(|v| v.as_str())
                    .ok_or_else(|| "Jellyfin did not return AccessToken".to_string())?;
                let uid = val
                    .pointer("/User/Id")
                    .and_then(|v| v.as_str())
                    .ok_or_else(|| "Jellyfin did not return User.Id".to_string())?;
                json!({ "userId": uid, "token": tok }).to_string()
            }
            _ => unreachable!(),
        }
    };
    let rec = NetworkServerRecord {
        id: existing
            .as_ref()
            .map(|e| e.id.clone())
            .unwrap_or_else(|| Uuid::new_v4().to_string()[..8].to_string()),
        label: label.trim().to_string(),
        protocol: proto,
        base_url: clean_url,
        username: username.trim().to_string(),
        has_credentials: !token.is_empty(),
        token,
        last_synced_at: existing.as_ref().and_then(|e| e.last_synced_at),
        track_count: existing.as_ref().map(|e| e.track_count).unwrap_or(0),
        created_at: existing
            .as_ref()
            .map(|e| e.created_at)
            .unwrap_or_else(|| Utc::now().timestamp_millis()),
    };
    db.upsert_network_server(&rec)?;
    Ok(rec)
}

pub fn network_server_test(db: &LibraryDb, id: &str) -> Result<Value, String> {
    let server = db
        .get_network_server(id)?
        .ok_or_else(|| "Server not found".to_string())?;
    match server.protocol.as_str() {
        "subsonic" => {
            let url = subsonic_url(&server, "ping", "")?;
            let val: Value = agent()
                .get(&url)
                .call()
                .map_err(|e| format!("Subsonic ping failed: {e}"))?
                .into_json()
                .map_err(|e| format!("Invalid Subsonic JSON: {e}"))?;
            let ok = val.pointer("/subsonic-response/status").and_then(|v| v.as_str()) == Some("ok");
            if !ok {
                let msg = val
                    .pointer("/subsonic-response/error/message")
                    .and_then(|v| v.as_str())
                    .unwrap_or("Authentication failed");
                return Err(msg.to_string());
            }
            Ok(json!({ "ok": true }))
        }
        "jellyfin" => {
            let creds: Value =
                serde_json::from_str(&server.token).map_err(|_| "Missing Jellyfin credentials")?;
            let uid = creds.get("userId").and_then(|v| v.as_str()).unwrap_or("");
            let tok = creds.get("token").and_then(|v| v.as_str()).unwrap_or("");
            agent()
                .get(&format!("{}/Users/{uid}", server.base_url.trim_end_matches('/')))
                .set("X-Emby-Authorization", &jellyfin_auth_header(Some(tok)))
                .call()
                .map_err(|e| format!("Jellyfin check failed: {e}"))?;
            Ok(json!({ "ok": true }))
        }
        "webdav" => {
            let resp = agent()
                .request("PROPFIND", &format!("{}/", server.base_url.trim_end_matches('/')))
                .set("Depth", "0")
                .set("Authorization", &format!("Basic {}", server.token))
                .call()
                .map_err(|e| format!("WebDAV connection failed: {e}"))?;
            let ok = (200..300).contains(&resp.status());
            Ok(json!({ "ok": ok, "status": resp.status() }))
        }
        other => Err(format!("Unsupported protocol: {other}")),
    }
}

pub fn network_server_sync(db: &mut LibraryDb, id: &str) -> Result<Value, String> {
    let server = db
        .get_network_server(id)?
        .ok_or_else(|| "Server not found".to_string())?;
    let inputs = match server.protocol.as_str() {
        "subsonic" => sync_subsonic(&server)?,
        "jellyfin" => sync_jellyfin(&server)?,
        "webdav" => sync_webdav(&server)?,
        other => return Err(format!("Unsupported protocol: {other}")),
    };
    let count = inputs.len();
    db.delete_tracks_by_prefix(&format!("net:{}:", server.id))?;
    db.upsert_tracks(&inputs)?;
    db.mark_network_server_synced(&server.id, count as i64)?;
    Ok(json!({ "synced": count, "server_id": server.id }))
}

fn sync_subsonic(server: &NetworkServerRecord) -> Result<Vec<TrackInput>, String> {
    let mut tracks = Vec::new();
    let mut offset = 0;
    loop {
        let url = subsonic_url(
            server,
            "getAlbumList2",
            &format!("type=alphabeticalByName&size=200&offset={offset}"),
        )?;
        let val: Value = agent()
            .get(&url)
            .call()
            .map_err(|e| format!("Subsonic sync error: {e}"))?
            .into_json()
            .map_err(|e| format!("Invalid Subsonic JSON: {e}"))?;
        let albums = val
            .pointer("/subsonic-response/albumList2/album")
            .and_then(|v| v.as_array())
            .cloned()
            .unwrap_or_default();
        if albums.is_empty() {
            break;
        }
        for alb in &albums {
            let alb_id = match alb.get("id").and_then(|v| v.as_str()) {
                Some(s) => s,
                None => continue,
            };
            let alb_url = subsonic_url(server, "getAlbum", &format!("id={}", percent_encode(alb_id)))?;
            let Ok(resp) = agent().get(&alb_url).call() else { continue };
            let Ok(detail) = resp.into_json::<Value>() else { continue };
            let songs = detail
                .pointer("/subsonic-response/album/song")
                .and_then(|v| v.as_array())
                .cloned()
                .unwrap_or_default();
            for s in songs {
                let sid = match s.get("id").and_then(|v| v.as_str()) {
                    Some(x) => x,
                    None => continue,
                };
                let title = s.get("title").and_then(|v| v.as_str()).unwrap_or("Untitled");
                let artist = s
                    .get("artist")
                    .and_then(|v| v.as_str())
                    .unwrap_or("Unknown Artist");
                let album_name = s.get("album").and_then(|v| v.as_str()).unwrap_or("");
                let dur_ms = s.get("duration").and_then(|v| v.as_i64()).unwrap_or(0) * 1000;
                let suffix = s.get("suffix").and_then(|v| v.as_str()).unwrap_or("flac");
                let stream_uri = subsonic_url(server, "stream", &format!("id={}", percent_encode(sid)))?;
                let art_uri = s
                    .get("coverArt")
                    .and_then(|v| v.as_str())
                    .and_then(|cid| subsonic_url(server, "getCoverArt", &format!("id={}&size=600", percent_encode(cid))).ok());
                tracks.push(TrackInput {
                    id: Some(format!("net:{}:{sid}", server.id)),
                    title: title.to_string(),
                    artist: artist.to_string(),
                    album: album_name.to_string(),
                    genre: s.get("genre").and_then(|v| v.as_str()).map(|x| x.to_string()),
                    duration_ms: dur_ms,
                    uri: stream_uri,
                    artwork_uri: art_uri,
                    codec: Some(suffix.to_lowercase()),
                    sample_rate_hz: s.get("samplingRate").and_then(|v| v.as_u64()).map(|n| n as u32),
                    bit_depth: s.get("bitDepth").and_then(|v| v.as_u64()).map(|n| n as u16),
                    bitrate_kbps: s.get("bitRate").and_then(|v| v.as_u64()).map(|n| n as u32),
                    folder_path: None,
                    year: s.get("year").and_then(|v| v.as_i64()).map(|n| n as i32),
                });
            }
        }
        offset += albums.len();
        if albums.len() < 200 || tracks.len() >= 5000 {
            break;
        }
    }
    Ok(tracks)
}

fn sync_jellyfin(server: &NetworkServerRecord) -> Result<Vec<TrackInput>, String> {
    let creds: Value =
        serde_json::from_str(&server.token).map_err(|_| "Missing Jellyfin credentials")?;
    let uid = creds.get("userId").and_then(|v| v.as_str()).unwrap_or("");
    let tok = creds.get("token").and_then(|v| v.as_str()).unwrap_or("");
    let base = server.base_url.trim_end_matches('/');
    let url = format!(
        "{base}/Users/{uid}/Items?IncludeItemTypes=Audio&Recursive=true&Fields=MediaSources,Genres&Limit=5000"
    );
    let val: Value = agent()
        .get(&url)
        .set("X-Emby-Authorization", &jellyfin_auth_header(Some(tok)))
        .call()
        .map_err(|e| format!("Jellyfin sync failed: {e}"))?
        .into_json()
        .map_err(|e| format!("Invalid Jellyfin JSON: {e}"))?;
    let items = val
        .get("Items")
        .and_then(|v| v.as_array())
        .cloned()
        .unwrap_or_default();
    let mut tracks = Vec::new();
    for item in items {
        let id = match item.get("Id").and_then(|v| v.as_str()) {
            Some(s) => s,
            None => continue,
        };
        let title = item.get("Name").and_then(|v| v.as_str()).unwrap_or("Untitled");
        let artist = item
            .get("AlbumArtist")
            .and_then(|v| v.as_str())
            .or_else(|| {
                item.get("Artists")
                    .and_then(|a| a.as_array())
                    .and_then(|a| a.first())
                    .and_then(|v| v.as_str())
            })
            .unwrap_or("Unknown Artist");
        let album = item.get("Album").and_then(|v| v.as_str()).unwrap_or("");
        let dur_ms = item
            .get("RunTimeTicks")
            .and_then(|v| v.as_i64())
            .map(|t| t / 10_000)
            .unwrap_or(0);
        let container = item
            .pointer("/MediaSources/0/Container")
            .and_then(|v| v.as_str())
            .unwrap_or("flac");
        let art = item
            .pointer("/ImageTags/Primary")
            .is_some()
            .then(|| format!("{base}/Items/{id}/Images/Primary?api_key={}", percent_encode(tok)));
        tracks.push(TrackInput {
            id: Some(format!("net:{}:{id}", server.id)),
            title: title.to_string(),
            artist: artist.to_string(),
            album: album.to_string(),
            genre: item
                .get("Genres")
                .and_then(|g| g.as_array())
                .and_then(|g| g.first())
                .and_then(|v| v.as_str())
                .map(|x| x.to_string()),
            duration_ms: dur_ms,
            uri: format!("{base}/Items/{id}/Download?api_key={}", percent_encode(tok)),
            artwork_uri: art,
            codec: Some(container.to_lowercase()),
            sample_rate_hz: item
                .pointer("/MediaSources/0/MediaStreams/0/SampleRate")
                .and_then(|v| v.as_u64())
                .map(|n| n as u32),
            bit_depth: item
                .pointer("/MediaSources/0/MediaStreams/0/BitDepth")
                .and_then(|v| v.as_u64())
                .map(|n| n as u16),
            bitrate_kbps: item
                .pointer("/MediaSources/0/Bitrate")
                .and_then(|v| v.as_u64())
                .map(|n| (n / 1000) as u32),
            folder_path: None,
            year: item.get("ProductionYear").and_then(|v| v.as_i64()).map(|n| n as i32),
        });
    }
    Ok(tracks)
}

fn sync_webdav(server: &NetworkServerRecord) -> Result<Vec<TrackInput>, String> {
    const AUDIO_EXTS: &[&str] = &["flac", "mp3", "m4a", "wav", "ogg", "opus", "aac", "aiff"];
    let base = server.base_url.trim_end_matches('/');
    let origin = base
        .find("://")
        .and_then(|i| base[i + 3..].find('/').map(|j| &base[..i + 3 + j]))
        .unwrap_or(base);
    let mut visited = HashSet::new();
    let mut queue = VecDeque::new();
    queue.push_back((format!("{base}/"), 0usize));
    let mut tracks = Vec::new();

    while let Some((dir_url, depth)) = queue.pop_front() {
        if depth > 5 || tracks.len() >= 2000 || !visited.insert(dir_url.clone()) {
            continue;
        }
        let Ok(resp) = agent()
            .request("PROPFIND", &dir_url)
            .set("Depth", "1")
            .set("Authorization", &format!("Basic {}", server.token))
            .call()
        else {
            continue;
        };
        let Ok(xml) = resp.into_string() else { continue };
        for href in extract_xml_hrefs(&xml) {
            let full = if href.starts_with("http://") || href.starts_with("https://") {
                href
            } else {
                format!("{origin}{}", if href.starts_with('/') { "" } else { "/" }).to_string() + &href
            };
            if full.trim_end_matches('/') == dir_url.trim_end_matches('/') {
                continue;
            }
            if full.ends_with('/') {
                queue.push_back((full, depth + 1));
                continue;
            }
            let lower = full.to_lowercase();
            if let Some(ext) = AUDIO_EXTS.iter().find(|e| lower.ends_with(&format!(".{e}"))) {
                let segs: Vec<&str> = full.trim_end_matches('/').split('/').collect();
                let filename = segs.last().copied().unwrap_or("Track");
                let title = filename
                    .rsplit_once('.')
                    .map(|(n, _)| n)
                    .unwrap_or(filename)
                    .replace("%20", " ");
                let album = segs
                    .len()
                    .checked_sub(2)
                    .and_then(|i| segs.get(i))
                    .map(|s| s.replace("%20", " "))
                    .unwrap_or_else(|| "WebDAV".to_string());
                let artist = segs
                    .len()
                    .checked_sub(3)
                    .and_then(|i| segs.get(i))
                    .map(|s| s.replace("%20", " "))
                    .unwrap_or_else(|| "Unknown Artist".to_string());
                let hash = md5_hex(full.as_bytes());
                let folder_path = Some(format!("WebDAV/{album}"));
                tracks.push(TrackInput {
                    id: Some(format!("net:{}:{}", server.id, &hash[..12])),
                    title,
                    artist,
                    album,
                    genre: None,
                    duration_ms: 0,
                    uri: full,
                    artwork_uri: None,
                    codec: Some((*ext).to_string()),
                    sample_rate_hz: None,
                    bit_depth: None,
                    bitrate_kbps: None,
                    folder_path,
                    year: None,
                });
                if tracks.len() >= 2000 {
                    break;
                }
            }
        }
    }
    Ok(tracks)
}

fn extract_xml_hrefs(xml: &str) -> Vec<String> {
    let mut out = Vec::new();
    let lower = xml.to_lowercase();
    let mut idx = 0;
    while let Some(pos) = lower[idx..].find("href>") {
        let start = idx + pos + 5;
        if let Some(end_rel) = lower[start..].find("</") {
            let val = xml[start..start + end_rel].trim();
            if !val.is_empty() {
                out.push(val.replace("&amp;", "&"));
            }
            idx = start + end_rel + 2;
        } else {
            break;
        }
    }
    out
}

// --- Internet Radio ---

pub fn radio_search(query: &str, limit: usize) -> Result<Vec<RadioStation>, String> {
    let q = query.trim();
    let url = if q.is_empty() {
        format!(
            "{RADIO_BROWSER_BASE}?hidebroken=true&bitrateMin=128&order=clickcount&reverse=true&limit={}",
            limit.clamp(1, 50)
        )
    } else {
        format!(
            "{RADIO_BROWSER_BASE}?name={}&hidebroken=true&bitrateMin=128&order=votes&reverse=true&limit={}",
            percent_encode(q),
            limit.clamp(1, 50)
        )
    };
    let arr: Vec<Value> = agent()
        .get(&url)
        .set("User-Agent", "LokalNative/3.1")
        .call()
        .map_err(|e| format!("Radio search failed: {e}"))?
        .into_json()
        .map_err(|e| format!("Invalid radio JSON: {e}"))?;
    Ok(arr
        .into_iter()
        .filter_map(|s| {
            let stream = s
                .get("url_resolved")
                .or_else(|| s.get("url"))
                .and_then(|v| v.as_str())?
                .to_string();
            if !stream.starts_with("http://") && !stream.starts_with("https://") {
                return None;
            }
            Some(RadioStation {
                id: s
                    .get("stationuuid")
                    .and_then(|v| v.as_str())
                    .unwrap_or(&stream)
                    .to_string(),
                name: s
                    .get("name")
                    .and_then(|v| v.as_str())
                    .unwrap_or("Radio Station")
                    .trim()
                    .to_string(),
                url: stream,
                codec: s
                    .get("codec")
                    .and_then(|v| v.as_str())
                    .unwrap_or("MP3")
                    .to_string(),
                bitrate_kbps: s.get("bitrate").and_then(|v| v.as_u64()).unwrap_or(0) as u32,
                country: s
                    .get("country")
                    .and_then(|v| v.as_str())
                    .unwrap_or("")
                    .to_string(),
                tags: s
                    .get("tags")
                    .and_then(|v| v.as_str())
                    .unwrap_or("")
                    .to_string(),
                favicon: s
                    .get("favicon")
                    .and_then(|v| v.as_str())
                    .filter(|f| f.starts_with("https://"))
                    .map(|f| f.to_string()),
            })
        })
        .collect())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn kouzu_key_normalization_strips_bearer_and_rejects_spaces() {
        assert_eq!(normalize_kouzu_key("Bearer abc123").unwrap(), "abc123");
        assert_eq!(normalize_kouzu_key("  xyz789  ").unwrap(), "xyz789");
        assert!(normalize_kouzu_key("bad key").is_err());
        assert!(normalize_kouzu_key("").is_err());
    }

    #[test]
    fn soundcloud_client_id_and_artwork_upgrade() {
        let js = r#"var cfg={client_id:"ABCDEFGHIJKLMNOPQRSTUVWXYZ012345"};"#;
        assert_eq!(
            soundcloud_extract_client_id(js).as_deref(),
            Some("ABCDEFGHIJKLMNOPQRSTUVWXYZ012345")
        );
        assert_eq!(
            soundcloud_upgrade_artwork(Some("https://i1.sndcdn.com/artworks-123-large.jpg")),
            Some("https://i1.sndcdn.com/artworks-123-t500x500.jpg".to_string())
        );
    }

    #[test]
    fn subsonic_token_matches_spec() {
        let tok = build_subsonic_token("sesame", Some("c19b2d"));
        assert_eq!(tok, "c19b2d:26719a1196d2a940705a59634eb18eab");
    }

    #[test]
    fn db_http_addons_and_network_servers_crud() {
        let db = LibraryDb::open(":memory:").unwrap();
        let addon = HttpAddonRecord {
            id: "a1".to_string(),
            label: "Demo".to_string(),
            endpoint: "https://example.com".to_string(),
            manifest_url: Some("https://example.com/manifest.json".to_string()),
            signing_key: "sec".to_string(),
            enabled: true,
            created_at: 1,
        };
        db.upsert_http_addon(&addon).unwrap();
        assert_eq!(db.list_http_addons().unwrap().len(), 1);
        db.set_http_addon_enabled("a1", false).unwrap();
        assert!(!db.list_http_addons().unwrap()[0].enabled);
        db.delete_http_addon("a1").unwrap();
        assert!(db.list_http_addons().unwrap().is_empty());

        let srv = network_server_save(
            &db,
            None,
            "My Navidrome",
            "subsonic",
            "https://music.example.com",
            "chey",
            "secret",
        )
        .unwrap();
        assert!(srv.has_credentials);
        assert!(srv.token.contains(':'));
        assert_eq!(db.list_network_servers().unwrap().len(), 1);
        db.delete_network_server(&srv.id).unwrap();
        assert!(db.list_network_servers().unwrap().is_empty());
    }
}
