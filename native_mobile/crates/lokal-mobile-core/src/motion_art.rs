use parking_lot::Mutex;
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use std::collections::HashMap;
use std::sync::OnceLock;
use std::time::{Duration, Instant};

use crate::accounts::percent_encode;
use crate::db::LibraryDb;
use crate::music_video::split_artist_credits;

const BROWSER_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36";
const SPOTIFY_CANVAS_HASH: &str = "575138ab27cd5c1b3e54da54d0a7cc8d85485402de26340c2145f0f6bb5e7a9f";
const SPOTIFY_SEARCH_HASH: &str = "bc1ca2fcd0ba1013a0fc88e6cc4f190af501851e3dafd3e1ef85840297694428";
const TIDAL_TOKEN: &str = "vNVdglQOjFJJGG2U";
const DEFAULT_SOURCES: &[&str] = &["apple", "tidal", "community", "m8tec", "spotify"];

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MotionCoverResult {
    pub url: String,
    pub vertical_url: Option<String>,
    pub source: String,
    pub is_spotify_canvas: bool,
    pub is_hls: bool,
}

static MOTION_CACHE: OnceLock<Mutex<HashMap<String, (Instant, Option<MotionCoverResult>)>>> = OnceLock::new();
static APPLE_JWT_CACHE: OnceLock<Mutex<Option<(Instant, String)>>> = OnceLock::new();
static COMMUNITY_CACHE: OnceLock<Mutex<Option<(Instant, Value)>>> = OnceLock::new();

fn motion_cache() -> &'static Mutex<HashMap<String, (Instant, Option<MotionCoverResult>)>> {
    MOTION_CACHE.get_or_init(|| Mutex::new(HashMap::new()))
}

pub fn clear_motion_cache() {
    motion_cache().lock().clear();
}

fn fast_agent() -> ureq::Agent {
    ureq::AgentBuilder::new()
        .timeout_connect(Duration::from_secs(5))
        .timeout_read(Duration::from_secs(8))
        .timeout_write(Duration::from_secs(5))
        .user_agent(BROWSER_UA)
        .build()
}

fn norm(s: &str) -> String {
    s.to_ascii_lowercase()
        .chars()
        .map(|c| if c.is_alphanumeric() { c } else { ' ' })
        .collect::<String>()
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
}

fn clean_title(s: &str) -> String {
    let mut out = s.trim().to_string();
    for marker in [" (feat.", " (ft.", " [feat.", " - Remaster", " (Remaster"] {
        if let Some(idx) = out.to_ascii_lowercase().find(&marker.to_ascii_lowercase()) {
            out = out[..idx].trim().to_string();
        }
    }
    out
}

pub fn resolve_motion_cover(
    db: &LibraryDb,
    title: &str,
    artist: &str,
    album: &str,
    spotify_access_token: Option<&str>,
    spotify_client_token: Option<&str>,
    spotify_canvas_hash: Option<&str>,
    spotify_search_hash: Option<&str>,
) -> Option<MotionCoverResult> {
    if db.get_setting("motion_covers_enabled").ok().flatten().as_deref() == Some("false") {
        return None;
    }
    let clean_t = clean_title(title);
    let primary_artist = split_artist_credits(artist)
        .into_iter()
        .next()
        .unwrap_or_else(|| artist.trim().to_string());
    if clean_t.is_empty() && album.trim().is_empty() {
        return None;
    }

    let enabled_sources: Vec<String> = db
        .get_setting("motion_cover_sources")
        .ok()
        .flatten()
        .filter(|s| !s.trim().is_empty())
        .map(|s| s.split(',').map(|x| x.trim().to_ascii_lowercase()).filter(|x| !x.is_empty()).collect())
        .unwrap_or_else(|| DEFAULT_SOURCES.iter().map(|s| s.to_string()).collect());
    let spotify_first = db.get_setting("motion_spotify_first").ok().flatten().as_deref() == Some("true");

    let mut order: Vec<String> = Vec::new();
    if spotify_first && enabled_sources.iter().any(|s| s == "spotify") {
        order.push("spotify".to_string());
    }
    for src in DEFAULT_SOURCES {
        if enabled_sources.iter().any(|s| s == src) && !order.iter().any(|o| o == src) {
            order.push((*src).to_string());
        }
    }
    if order.is_empty() {
        return None;
    }

    let cache_key = format!(
        "{}|{}|{}|{}",
        norm(&primary_artist),
        norm(&clean_t),
        norm(album),
        order.join(",")
    );
    if let Some((ts, cached)) = motion_cache().lock().get(&cache_key) {
        let ttl = if cached.is_some() { Duration::from_secs(86400) } else { Duration::from_secs(1800) };
        if ts.elapsed() < ttl {
            return cached.clone();
        }
    }

    let cached_sp: Value = db
        .get_setting("spotify_web_tokens_v1")
        .ok()
        .flatten()
        .and_then(|s| serde_json::from_str(&s).ok())
        .unwrap_or(Value::Null);
    let now_ms = chrono::Utc::now().timestamp_millis();
    let cached_sp_valid = cached_sp
        .get("expiresAtMs")
        .and_then(|v| v.as_i64())
        .map(|exp| exp > now_ms + 60_000)
        .unwrap_or(false);
    let has_sp_cookie = db
        .get_setting("spotify_cookie")
        .ok()
        .flatten()
        .map(|s| !s.trim().is_empty())
        .unwrap_or(false);
    let sp_access = spotify_access_token
        .filter(|s| !s.is_empty())
        .map(|s| s.to_string())
        .or_else(|| {
            if cached_sp_valid {
                cached_sp.get("accessToken").and_then(|v| v.as_str()).filter(|s| !s.is_empty()).map(|s| s.to_string())
            } else {
                None
            }
        })
        .or_else(|| {
            let cookie = db.get_setting("spotify_cookie").ok().flatten().unwrap_or_default();
            if cookie.trim().is_empty() {
                None
            } else {
                mint_spotify_access_direct(cookie.trim())
            }
        });
    let sp_client = spotify_client_token
        .filter(|s| !s.is_empty())
        .map(|s| s.to_string())
        .or_else(|| {
            if cached_sp_valid {
                cached_sp.get("clientToken").and_then(|v| v.as_str()).map(|s| s.to_string())
            } else {
                None
            }
        })
        .unwrap_or_default();
    let sp_canvas_h = spotify_canvas_hash
        .filter(|s| s.len() == 64)
        .or_else(|| cached_sp.pointer("/queryHashes/canvas").and_then(|v| v.as_str()).filter(|s| s.len() == 64))
        .unwrap_or(SPOTIFY_CANVAS_HASH);
    let sp_search_h = spotify_search_hash
        .filter(|s| s.len() == 64)
        .or_else(|| cached_sp.pointer("/queryHashes/searchTracks").and_then(|v| v.as_str()).filter(|s| s.len() == 64))
        .unwrap_or(SPOTIFY_SEARCH_HASH);

    let mut found = None;
    for src in &order {
        let attempt = match src.as_str() {
            "spotify" => sp_access
                .as_deref()
                .and_then(|tok| fetch_spotify_canvas(&clean_t, &primary_artist, album, tok, &sp_client, sp_canvas_h, sp_search_h)),
            "apple" => fetch_apple_moving_cover(&clean_t, &primary_artist, album),
            "tidal" => fetch_tidal_moving_cover(&clean_t, &primary_artist, album),
            "community" => fetch_community_canvas(&clean_t, &primary_artist, album),
            "m8tec" => fetch_m8tec_moving_cover(&clean_t, &primary_artist, album),
            _ => None,
        };
        if attempt.is_some() {
            found = attempt;
            break;
        }
    }

    // Never poison the negative cache if Spotify is connected & enabled but waiting on WebView token minting.
    let waiting_on_spotify_mint = found.is_none()
        && has_sp_cookie
        && sp_access.is_none()
        && order.iter().any(|s| s == "spotify");
    if !waiting_on_spotify_mint {
        let mut guard = motion_cache().lock();
        if guard.len() > 500 {
            guard.clear();
        }
        guard.insert(cache_key, (Instant::now(), found.clone()));
    }
    found
}

// ========================= SPOTIFY CANVAS =========================

fn mint_spotify_access_direct(sp_dc: &str) -> Option<String> {
    let val: Value = fast_agent()
        .get("https://open.spotify.com/get_access_token?reason=transport&productType=web_player")
        .set("Cookie", &format!("sp_dc={sp_dc}"))
        .set("App-Platform", "WebPlayer")
        .call()
        .ok()?
        .into_json()
        .ok()?;
    if val.get("isAnonymous").and_then(|v| v.as_bool()) == Some(true) {
        return None;
    }
    val.get("accessToken").and_then(|v| v.as_str()).map(|s| s.to_string())
}

fn resolve_spotify_track_uri(
    title: &str,
    artist: &str,
    album: &str,
    access_token: &str,
    client_token: &str,
    search_hash: &str,
) -> Option<String> {
    let target_title = norm(title);
    let target_artist = norm(artist);
    let target_album = norm(album);

    // 1. REST search
    let q = percent_encode(&format!("track:{title} artist:{artist}"));
    let rest_url = format!("https://api.spotify.com/v1/search?type=track&limit=10&q={q}");
    if let Ok(resp) = fast_agent()
        .get(&rest_url)
        .set("Authorization", &format!("Bearer {access_token}"))
        .call()
    {
        if let Ok(val) = resp.into_json::<Value>() {
            if let Some(items) = val.pointer("/tracks/items").and_then(|v| v.as_array()) {
                let mut best: Option<(i32, String)> = None;
                for item in items {
                    let uri = item.get("uri").and_then(|v| v.as_str()).unwrap_or("");
                    if !uri.starts_with("spotify:track:") { continue; }
                    let t = norm(item.get("name").and_then(|v| v.as_str()).unwrap_or(""));
                    let a = norm(item.pointer("/artists/0/name").and_then(|v| v.as_str()).unwrap_or(""));
                    let al = norm(item.pointer("/album/name").and_then(|v| v.as_str()).unwrap_or(""));
                    if t.is_empty() || a.is_empty() { continue; }
                    let mut score = 0;
                    if t == target_title { score += 5; } else if t.contains(&target_title) || target_title.contains(&t) { score += 2; }
                    if a == target_artist { score += 5; } else if a.contains(&target_artist) || target_artist.contains(&a) { score += 2; }
                    if !target_album.is_empty() && (al == target_album || al.contains(&target_album)) { score += 2; }
                    if score >= 6 && best.as_ref().map(|b| score > b.0).unwrap_or(true) {
                        best = Some((score, uri.to_string()));
                    }
                }
                if let Some((_, uri)) = best {
                    return Some(uri);
                }
            }
        }
    }

    // 2. Pathfinder GraphQL searchTracks fallback
    let body = json!({
        "variables": {
            "searchTerm": format!("{artist} {title}"),
            "offset": 0,
            "limit": 10,
            "numberOfTopResults": 5,
            "includeAudiobooks": false
        },
        "operationName": "searchTracks",
        "extensions": { "persistedQuery": { "version": 1, "sha256Hash": search_hash } }
    });
    let mut req = fast_agent()
        .post("https://api-partner.spotify.com/pathfinder/v2/query")
        .set("Authorization", &format!("Bearer {access_token}"))
        .set("App-Platform", "WebPlayer")
        .set("Origin", "https://open.spotify.com")
        .set("Referer", "https://open.spotify.com/");
    if !client_token.is_empty() {
        req = req.set("client-token", client_token);
    }
    let val: Value = req.send_json(body).ok()?.into_json().ok()?;
    let items = val.pointer("/data/searchV2/tracksV2/items").and_then(|v| v.as_array())?;
    for item in items {
        let Some(d) = item.pointer("/item/data") else { continue };
        let uri = d.get("uri").and_then(|v| v.as_str()).unwrap_or("");
        if !uri.starts_with("spotify:track:") { continue; }
        let t = norm(d.get("name").and_then(|v| v.as_str()).unwrap_or(""));
        let a = norm(d.pointer("/artists/items/0/profile/name").and_then(|v| v.as_str()).unwrap_or(""));
        if (t == target_title || t.contains(&target_title)) && (a == target_artist || a.contains(&target_artist)) {
            return Some(uri.to_string());
        }
    }
    None
}

pub fn encode_canvas_protobuf_request(track_uri: &str) -> Vec<u8> {
    fn write_varint(buf: &mut Vec<u8>, mut n: usize) {
        loop {
            let mut b = (n & 0x7F) as u8;
            n >>= 7;
            if n != 0 {
                b |= 0x80;
            }
            buf.push(b);
            if n == 0 {
                break;
            }
        }
    }
    let uri_bytes = track_uri.as_bytes();
    let mut inner = Vec::with_capacity(uri_bytes.len() + 4);
    inner.push(0x0A); // field 1, wire type 2 (string)
    write_varint(&mut inner, uri_bytes.len());
    inner.extend_from_slice(uri_bytes);

    let mut outer = Vec::with_capacity(inner.len() + 4);
    outer.push(0x0A); // field 1, wire type 2 (EntityCanvasRequest)
    write_varint(&mut outer, inner.len());
    outer.extend_from_slice(&inner);
    outer
}

pub fn extract_canvas_mp4_from_protobuf(bytes: &[u8]) -> Option<String> {
    let text = String::from_utf8_lossy(bytes);
    let mut idx = 0;
    while let Some(pos) = text[idx..].find("https://") {
        let start = idx + pos;
        let rest = &text[start..];
        let max_end = rest
            .find(|c: char| c.is_control() || c.is_whitespace() || c == '"' || c == '\'')
            .unwrap_or(rest.len());
        let chunk = &rest[..max_end];
        if let Some(mp4_pos) = chunk.find(".mp4") {
            let candidate = &chunk[..mp4_pos + 4];
            if candidate.contains("cnvs") || candidate.contains("scdn.co") || candidate.contains("spotify") {
                return Some(candidate.to_string());
            }
        }
        idx = start + 8;
    }
    None
}

fn fetch_spotify_canvas(
    title: &str,
    artist: &str,
    album: &str,
    access_token: &str,
    client_token: &str,
    canvas_hash: &str,
    search_hash: &str,
) -> Option<MotionCoverResult> {
    let track_uri = resolve_spotify_track_uri(title, artist, album, access_token, client_token, search_hash)?;

    // 1. Pathfinder GraphQL canvas
    let body = json!({
        "variables": { "trackUri": track_uri },
        "operationName": "canvas",
        "extensions": { "persistedQuery": { "version": 1, "sha256Hash": canvas_hash } }
    });
    let mut req = fast_agent()
        .post("https://api-partner.spotify.com/pathfinder/v2/query")
        .set("Authorization", &format!("Bearer {access_token}"))
        .set("App-Platform", "WebPlayer")
        .set("Origin", "https://open.spotify.com")
        .set("Referer", "https://open.spotify.com/");
    if !client_token.is_empty() {
        req = req.set("client-token", client_token);
    }
    if let Ok(resp) = req.send_json(body) {
        if let Ok(val) = resp.into_json::<Value>() {
            if let Some(url) = val.pointer("/data/trackUnion/canvas/url").and_then(|v| v.as_str()) {
                if url.starts_with("https://") && url.contains(".mp4") {
                    return Some(MotionCoverResult {
                        url: url.to_string(),
                        vertical_url: Some(url.to_string()),
                        source: "spotify".to_string(),
                        is_spotify_canvas: true,
                        is_hls: false,
                    });
                }
            }
        }
    }

    // 2. spclient protobuf fallback
    let pb_body = encode_canvas_protobuf_request(&track_uri);
    let mut pbreq = fast_agent()
        .post("https://spclient.wg.spotify.com/canvaz-cache/v0/canvases")
        .set("Accept", "application/protobuf")
        .set("Content-Type", "application/protobuf")
        .set("User-Agent", "Spotify/9.0.34.593 iOS/18.4 (iPhone15,3)")
        .set("Authorization", &format!("Bearer {access_token}"));
    if !client_token.is_empty() {
        pbreq = pbreq.set("client-token", client_token);
    }
    let resp = pbreq.send_bytes(&pb_body).ok()?;
    let mut raw = Vec::new();
    std::io::Read::read_to_end(&mut resp.into_reader(), &mut raw).ok()?;
    let url = extract_canvas_mp4_from_protobuf(&raw)?;
    Some(MotionCoverResult {
        url: url.clone(),
        vertical_url: Some(url),
        source: "spotify".to_string(),
        is_spotify_canvas: true,
        is_hls: false,
    })
}

// ========================= APPLE MUSIC MOVING COVERS =========================

fn apple_webplay_jwt() -> Option<String> {
    let lock = APPLE_JWT_CACHE.get_or_init(|| Mutex::new(None));
    if let Some((ts, tok)) = lock.lock().as_ref() {
        if ts.elapsed() < Duration::from_secs(3600) {
            return Some(tok.clone());
        }
    }
    let html = fast_agent()
        .get("https://music.apple.com/us/browse")
        .call()
        .ok()?
        .into_string()
        .ok()?;
    let mut js_paths = Vec::new();
    let mut pos = 0;
    while let Some(i) = html[pos..].find("/assets/index") {
        let start = pos + i;
        let rest = &html[start..];
        if let Some(end) = rest.find(".js") {
            let p = &rest[..end + 3];
            if p.len() < 100 && !js_paths.contains(&p.to_string()) {
                js_paths.push(p.to_string());
                if js_paths.len() >= 2 { break; }
            }
        }
        pos = start + 13;
    }
    for path in js_paths {
        let url = format!("https://music.apple.com{path}");
        let Ok(resp) = fast_agent().get(&url).call() else { continue };
        let Ok(js) = resp.into_string() else { continue };
        let mut scan = 0;
        while let Some(i) = js[scan..].find("eyJhbGciOiJFUzI1NiIs") {
            let start = scan + i;
            let rest = &js[start..];
            let end = rest
                .find(|c: char| !(c.is_ascii_alphanumeric() || c == '-' || c == '_' || c == '.'))
                .unwrap_or(rest.len());
            let tok = &rest[..end];
            if tok.matches('.').count() == 2 && tok.len() > 80 {
                *lock.lock() = Some((Instant::now(), tok.to_string()));
                return Some(tok.to_string());
            }
            scan = start + 20;
        }
    }
    None
}

fn extract_editorial_video(ev: &Value) -> (Option<String>, Option<String>) {
    let pick = |keys: &[&str]| -> Option<String> {
        for k in keys {
            if let Some(obj) = ev.get(*k) {
                for field in ["video", "videoUrl", "hlsUrl", "url"] {
                    if let Some(u) = obj.get(field).and_then(|v| v.as_str()).filter(|s| s.starts_with("https://")) {
                        return Some(u.to_string());
                    }
                }
            }
        }
        None
    };
    let square = pick(&["motionDetailSquare", "motionSquareVideo1x1", "motionDetailRaw"]);
    let tall = pick(&["motionDetailTall", "motionTallVideo3x4"]);
    (square.or_else(|| tall.clone()), tall)
}

fn bound_hls_variant(m3u8_url: &str) -> String {
    if !m3u8_url.contains(".m3u8") {
        return m3u8_url.to_string();
    }
    let Ok(resp) = fast_agent().get(m3u8_url).call() else { return m3u8_url.to_string() };
    let Ok(body) = resp.into_string() else { return m3u8_url.to_string() };
    let base = m3u8_url.rsplit_once('/').map(|(b, _)| b).unwrap_or("");
    let lines: Vec<&str> = body.lines().map(|l| l.trim()).collect();
    let mut best: Option<(u32, String)> = None;
    for i in 0..lines.len() {
        let line = lines[i];
        if !line.starts_with("#EXT-X-STREAM-INF:") || !line.contains("avc1") {
            continue;
        }
        let Some(res_pos) = line.find("RESOLUTION=") else { continue };
        let res_part = &line[res_pos + 11..];
        let res_token = res_part.split(',').next().unwrap_or("");
        let Some((w_s, _)) = res_token.split_once('x') else { continue };
        let Ok(w) = w_s.parse::<u32>() else { continue };
        if !(480..=960).contains(&w) { continue; }
        let Some(next_line) = lines.get(i + 1).copied().filter(|l| !l.is_empty() && !l.starts_with('#')) else { continue };
        let resolved = if next_line.starts_with("http://") || next_line.starts_with("https://") {
            next_line.to_string()
        } else {
            format!("{base}/{next_line}")
        };
        if best.as_ref().map(|b| w > b.0).unwrap_or(true) {
            best = Some((w, resolved));
        }
    }
    best.map(|(_, u)| u).unwrap_or_else(|| m3u8_url.to_string())
}

fn fetch_apple_moving_cover(title: &str, artist: &str, album: &str) -> Option<MotionCoverResult> {
    let target_artist = norm(artist);
    let target_title = norm(title);
    let target_album = norm(album);

    // Layer 1: Direct Apple Music AMP API
    if let Some(jwt) = apple_webplay_jwt() {
        let term = percent_encode(&format!("{artist} {title} {album}").trim());
        let url = format!("https://amp-api.music.apple.com/v1/catalog/us/search?term={term}&types=songs&limit=10&extend=editorialVideo&include=albums");
        if let Ok(resp) = fast_agent()
            .get(&url)
            .set("Authorization", &format!("Bearer {jwt}"))
            .set("Origin", "https://music.apple.com")
            .set("Referer", "https://music.apple.com/")
            .call()
        {
            if let Ok(val) = resp.into_json::<Value>() {
                if let Some(songs) = val.pointer("/results/songs/data").and_then(|v| v.as_array()) {
                    for s in songs {
                        let sn = norm(s.pointer("/attributes/name").and_then(|v| v.as_str()).unwrap_or(""));
                        let sa = norm(s.pointer("/attributes/artistName").and_then(|v| v.as_str()).unwrap_or(""));
                        if !(sa.contains(&target_artist) || target_artist.contains(&sa)) { continue; }
                        if !target_title.is_empty() && !(sn == target_title || sn.contains(&target_title) || target_title.contains(&sn)) {
                            continue;
                        }
                        if let Some(ev) = s.pointer("/attributes/editorialVideo") {
                            let (sq, tall) = extract_editorial_video(ev);
                            if let Some(u) = sq {
                                let bounded = bound_hls_variant(&u);
                                return Some(MotionCoverResult {
                                    is_hls: bounded.contains(".m3u8"),
                                    url: bounded,
                                    vertical_url: tall.map(|t| bound_hls_variant(&t)),
                                    source: "apple".to_string(),
                                    is_spotify_canvas: false,
                                });
                            }
                        }
                        if let Some(alb_id) = s.pointer("/relationships/albums/data/0/id").and_then(|v| v.as_str()) {
                            let aurl = format!("https://amp-api.music.apple.com/v1/catalog/us/albums/{alb_id}?extend=editorialVideo");
                            if let Ok(aresp) = fast_agent()
                                .get(&aurl)
                                .set("Authorization", &format!("Bearer {jwt}"))
                                .set("Origin", "https://music.apple.com")
                                .set("Referer", "https://music.apple.com/")
                                .call()
                            {
                                if let Ok(aval) = aresp.into_json::<Value>() {
                                    if let Some(ev) = aval.pointer("/data/0/attributes/editorialVideo") {
                                        let (sq, tall) = extract_editorial_video(ev);
                                        if let Some(u) = sq {
                                            let bounded = bound_hls_variant(&u);
                                            return Some(MotionCoverResult {
                                                is_hls: bounded.contains(".m3u8"),
                                                url: bounded,
                                                vertical_url: tall.map(|t| bound_hls_variant(&t)),
                                                source: "apple".to_string(),
                                                is_spotify_canvas: false,
                                            });
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Layer 2: artwork.boidu.dev fallback (1:1 Flutter animated_artwork_service.dart)
    let mut boidu_urls = Vec::new();
    let itunes_q = percent_encode(&format!("{artist} {}", if !album.trim().is_empty() { album } else { title }));
    if let Ok(resp) = fast_agent()
        .get(&format!("https://itunes.apple.com/search?term={itunes_q}&media=music&entity=album&limit=5"))
        .call()
    {
        if let Ok(val) = resp.into_json::<Value>() {
            if let Some(arr) = val.get("results").and_then(|v| v.as_array()) {
                for r in arr {
                    let ra = norm(r.get("artistName").and_then(|v| v.as_str()).unwrap_or(""));
                    let ral = norm(r.get("collectionName").and_then(|v| v.as_str()).unwrap_or(""));
                    if !(ra.contains(&target_artist) || target_artist.contains(&ra)) { continue; }
                    if !target_album.is_empty() && !(ral.contains(&target_album) || target_album.contains(&ral)) { continue; }
                    if let Some(cid) = r.get("collectionId").and_then(|v| v.as_i64()) {
                        boidu_urls.push(format!("https://artwork.boidu.dev/?id={cid}"));
                        break;
                    }
                }
            }
        }
    }
    let fallback_s = if !title.is_empty() { title } else { album };
    boidu_urls.push(format!(
        "https://artwork.boidu.dev/?s={}&a={}&al={}&storefront=us",
        percent_encode(fallback_s),
        percent_encode(artist),
        percent_encode(album)
    ));

    for bu in boidu_urls {
        let Ok(resp) = fast_agent().get(&bu).call() else { continue };
        let Ok(val) = resp.into_json::<Value>() else { continue };
        let sq = val
            .get("animated")
            .or_else(|| val.get("videoUrl"))
            .and_then(|v| v.as_str())
            .filter(|s| s.starts_with("https://"));
        let tall = val
            .get("animatedVertical")
            .or_else(|| val.get("videoUrlVertical"))
            .and_then(|v| v.as_str())
            .filter(|s| s.starts_with("https://"));
        if let Some(u) = sq.or(tall) {
            let bounded = bound_hls_variant(u);
            return Some(MotionCoverResult {
                is_hls: bounded.contains(".m3u8"),
                url: bounded,
                vertical_url: tall.map(bound_hls_variant),
                source: "apple".to_string(),
                is_spotify_canvas: false,
            });
        }
    }
    None
}

// ========================= TIDAL / COMMUNITY / M8TEC =========================

fn fetch_tidal_moving_cover(title: &str, artist: &str, album: &str) -> Option<MotionCoverResult> {
    let q = percent_encode(&format!("{artist} {title}"));
    let url = format!("https://api.tidal.com/v1/search?query={q}&limit=10&types=TRACKS&countryCode=US");
    let val: Value = fast_agent()
        .get(&url)
        .set("X-Tidal-Token", TIDAL_TOKEN)
        .call()
        .ok()?
        .into_json()
        .ok()?;
    let target_artist = norm(artist);
    let target_title = norm(title);
    let target_album = norm(album);
    let items = val.pointer("/tracks/items").and_then(|v| v.as_array())?;
    for it in items {
        let tn = norm(it.get("title").and_then(|v| v.as_str()).unwrap_or(""));
        let ta = norm(it.pointer("/artist/name").and_then(|v| v.as_str()).unwrap_or(""));
        let tal = norm(it.pointer("/album/title").and_then(|v| v.as_str()).unwrap_or(""));
        if !(ta.contains(&target_artist) || target_artist.contains(&ta)) { continue; }
        if !(tn == target_title || tn.contains(&target_title) || (!target_album.is_empty() && tal == target_album)) { continue; }
        if let Some(vc) = it.pointer("/album/videoCover").and_then(|v| v.as_str()).filter(|s| s.len() >= 16) {
            let slashed = vc.replace('-', "/");
            let mp4 = format!("https://resources.tidal.com/videos/{slashed}/1280x1280.mp4");
            return Some(MotionCoverResult {
                url: mp4,
                vertical_url: None,
                source: "tidal".to_string(),
                is_spotify_canvas: false,
                is_hls: false,
            });
        }
    }
    None
}

fn fetch_community_canvas(title: &str, artist: &str, album: &str) -> Option<MotionCoverResult> {
    let lock = COMMUNITY_CACHE.get_or_init(|| Mutex::new(None));
    let data = {
        let mut g = lock.lock();
        if let Some((ts, v)) = g.as_ref() {
            if ts.elapsed() < Duration::from_secs(1800) {
                v.clone()
            } else {
                let fetched = fast_agent()
                    .get("https://vivimusicanvas.mkmdevilmi.workers.dev/canvas.json")
                    .call()
                    .ok()?
                    .into_json::<Value>()
                    .ok()?;
                *g = Some((Instant::now(), fetched.clone()));
                fetched
            }
        } else {
            let fetched = fast_agent()
                .get("https://vivimusicanvas.mkmdevilmi.workers.dev/canvas.json")
                .call()
                .ok()?
                .into_json::<Value>()
                .ok()?;
            *g = Some((Instant::now(), fetched.clone()));
            fetched
        }
    };
    let ta = norm(artist);
    let tt = norm(title);
    let tal = norm(album);
    let arr = data.as_array().or_else(|| data.get("items").and_then(|v| v.as_array()))?;
    for entry in arr {
        let ea = norm(entry.get("artist").and_then(|v| v.as_str()).unwrap_or(""));
        let et = norm(entry.get("title").and_then(|v| v.as_str()).unwrap_or(""));
        let eal = norm(entry.get("album").and_then(|v| v.as_str()).unwrap_or(""));
        if ea == ta && (et == tt || (!tal.is_empty() && eal == tal)) {
            if let Some(u) = entry.get("url").or_else(|| entry.get("canvasUrl")).and_then(|v| v.as_str()).filter(|s| s.starts_with("https://")) {
                return Some(MotionCoverResult {
                    is_hls: u.contains(".m3u8"),
                    url: u.to_string(),
                    vertical_url: None,
                    source: "community".to_string(),
                    is_spotify_canvas: false,
                });
            }
        }
    }
    None
}

fn fetch_m8tec_moving_cover(title: &str, artist: &str, album: &str) -> Option<MotionCoverResult> {
    let mut url = format!(
        "https://artwork.m8tec.top/api/v1/artwork/search?artist={}&title={}",
        percent_encode(artist),
        percent_encode(title)
    );
    if !album.trim().is_empty() {
        url.push_str("&album=");
        url.push_str(&percent_encode(album));
    }
    let val: Value = fast_agent().get(&url).call().ok()?.into_json().ok()?;
    let u = val
        .get("url")
        .or_else(|| val.pointer("/data/url"))
        .and_then(|v| v.as_str())
        .filter(|s| s.starts_with("https://"));
    let tall = val
        .get("url_tall")
        .or_else(|| val.pointer("/data/url_tall"))
        .and_then(|v| v.as_str())
        .filter(|s| s.starts_with("https://"));
    let chosen = u.or(tall)?;
    Some(MotionCoverResult {
        is_hls: chosen.contains(".m3u8"),
        url: chosen.to_string(),
        vertical_url: tall.map(|s| s.to_string()),
        source: "m8tec".to_string(),
        is_spotify_canvas: false,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn spotify_canvas_protobuf_encode_and_extract() {
        let req = encode_canvas_protobuf_request("spotify:track:4cOdK2wGLETKBW3PvgPWqT");
        assert_eq!(req[0], 0x0A);
        assert_eq!(req[2], 0x0A);
        let fake_resp = b"\x0a\x40\x12\x38https://canvaz.scdn.co/upload/artist/abc/video/123.cnvs.mp4\x2a\x24spotify:track:4cOdK2wGLETKBW3PvgPWqT";
        assert_eq!(
            extract_canvas_mp4_from_protobuf(fake_resp).as_deref(),
            Some("https://canvaz.scdn.co/upload/artist/abc/video/123.cnvs.mp4")
        );
    }
}
