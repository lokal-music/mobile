use chrono::Utc;
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use sha2::{Digest, Sha256};
use std::collections::BTreeMap;
use std::time::Duration;

use crate::db::LibraryDb;

const LASTFM_BASE_URL: &str = "https://ws.audioscrobbler.com/2.0/";
const LISTENBRAINZ_BASE_URL: &str = "https://api.listenbrainz.org";

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AccountsStatus {
    pub listenbrainz_connected: bool,
    pub listenbrainz_username: String,
    pub lastfm_has_api_keys: bool,
    pub lastfm_connected: bool,
    pub lastfm_username: String,
    pub spotify_connected: bool,
    pub spotify_username: String,
    pub spotify_auto_update_playlists: bool,
    pub spotify_sync_likes: bool,
    pub ytm_connected: bool,
    pub ytm_username: String,
}

fn http_agent() -> ureq::Agent {
    ureq::AgentBuilder::new()
        .timeout_connect(Duration::from_secs(10))
        .timeout_read(Duration::from_secs(15))
        .timeout_write(Duration::from_secs(10))
        .build()
}

pub fn accounts_status(db: &LibraryDb) -> Result<AccountsStatus, String> {
    let get = |k: &str| db.get_setting(k).ok().flatten().unwrap_or_default();
    let lb_token = get("lb_token");
    let lb_user = get("lb_username");
    let lf_key = get("lastfm_api_key");
    let lf_sec = get("lastfm_shared_secret");
    let lf_sk = get("lastfm_session_key");
    let lf_user = get("lastfm_username");
    let sp_cookie = get("spotify_cookie");
    let sp_user = get("spotify_username");
    let ytm_cookies = get("ytm_cookies_json");
    let ytm_user = get("ytm_username");
    Ok(AccountsStatus {
        listenbrainz_connected: !lb_token.is_empty(),
        listenbrainz_username: lb_user,
        lastfm_has_api_keys: !lf_key.is_empty() && !lf_sec.is_empty(),
        lastfm_connected: !lf_sk.is_empty(),
        lastfm_username: lf_user,
        spotify_connected: !sp_cookie.is_empty(),
        spotify_username: sp_user,
        spotify_auto_update_playlists: get("spotify_auto_update_playlists") == "true",
        spotify_sync_likes: get("spotify_sync_likes") == "true",
        ytm_connected: !ytm_cookies.is_empty(),
        ytm_username: ytm_user,
    })
}

// --- ListenBrainz ---

pub fn connect_listenbrainz(db: &LibraryDb, raw_token: &str) -> Result<Value, String> {
    let token = raw_token.trim();
    if token.is_empty() {
        return Err("Please enter your ListenBrainz user token.".to_string());
    }
    let resp = http_agent()
        .get(&format!("{LISTENBRAINZ_BASE_URL}/1/validate-token"))
        .set("Authorization", &format!("Token {token}"))
        .call()
        .map_err(|e| format!("Could not reach ListenBrainz: {e}"))?;
    let body: Value = resp
        .into_json()
        .map_err(|e| format!("Invalid ListenBrainz response: {e}"))?;
    let valid = body.get("valid").and_then(|v| v.as_bool()).unwrap_or(false);
    if !valid {
        let msg = body
            .get("message")
            .and_then(|v| v.as_str())
            .unwrap_or("Invalid ListenBrainz token.");
        return Err(msg.to_string());
    }
    let username = body
        .get("user_name")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_string();
    db.set_setting("lb_token", token)?;
    db.set_setting("lb_username", &username)?;
    db.set_setting("listenbrainz_connected", "true")?;
    Ok(json!({ "connected": true, "username": username }))
}

pub fn disconnect_listenbrainz(db: &LibraryDb) -> Result<Value, String> {
    db.delete_setting("lb_token")?;
    db.delete_setting("lb_username")?;
    db.set_setting("listenbrainz_connected", "false")?;
    Ok(json!({ "connected": false }))
}

pub fn submit_listenbrainz(
    db: &LibraryDb,
    title: &str,
    artist: &str,
    album: &str,
    duration_ms: i64,
    now_playing: bool,
    listened_at_sec: Option<i64>,
) -> Result<Value, String> {
    let token = db
        .get_setting("lb_token")?
        .filter(|s| !s.is_empty())
        .ok_or_else(|| "ListenBrainz is not connected".to_string())?;
    let mut track_meta = json!({
        "artist_name": artist,
        "track_name": title,
    });
    if !album.trim().is_empty() {
        track_meta["release_name"] = json!(album);
    }
    if duration_ms > 0 {
        track_meta["additional_info"] = json!({ "duration_ms": duration_ms });
    }
    let payload = if now_playing {
        json!({
            "listen_type": "playing_now",
            "payload": [{ "track_metadata": track_meta }]
        })
    } else {
        let ts = listened_at_sec.unwrap_or_else(|| Utc::now().timestamp());
        json!({
            "listen_type": "single",
            "payload": [{ "listened_at": ts, "track_metadata": track_meta }]
        })
    };
    let resp = http_agent()
        .post(&format!("{LISTENBRAINZ_BASE_URL}/1/submit-listens"))
        .set("Authorization", &format!("Token {token}"))
        .set("Content-Type", "application/json")
        .send_json(payload)
        .map_err(|e| format!("ListenBrainz submit failed: {e}"))?;
    let status = resp.status();
    Ok(json!({ "ok": (200..300).contains(&status), "status": status }))
}

// --- Last.fm ---

pub fn lastfm_sign(params: &BTreeMap<String, String>, shared_secret: &str) -> String {
    let mut raw = String::new();
    for (k, v) in params {
        if k == "format" || k == "callback" {
            continue;
        }
        raw.push_str(k);
        raw.push_str(v);
    }
    raw.push_str(shared_secret);
    md5_hex(raw.as_bytes())
}

pub fn save_lastfm_api_keys(
    db: &LibraryDb,
    api_key: &str,
    shared_secret: &str,
) -> Result<Value, String> {
    let k = api_key.trim();
    let s = shared_secret.trim();
    if k.is_empty() || s.is_empty() {
        return Err("Both Last.fm API key and shared secret are required.".to_string());
    }
    db.set_setting("lastfm_api_key", k)?;
    db.set_setting("lastfm_shared_secret", s)?;
    Ok(json!({ "saved": true }))
}

fn lastfm_post(
    params_in: &[(&str, &str)],
    api_key: &str,
    shared_secret: &str,
) -> Result<Value, String> {
    let mut params = BTreeMap::new();
    for (k, v) in params_in {
        params.insert((*k).to_string(), (*v).to_string());
    }
    params.insert("api_key".to_string(), api_key.to_string());
    let sig = lastfm_sign(&params, shared_secret);
    params.insert("api_sig".to_string(), sig);
    params.insert("format".to_string(), "json".to_string());

    let form: Vec<(&str, &str)> = params
        .iter()
        .map(|(k, v)| (k.as_str(), v.as_str()))
        .collect();
    let resp = http_agent()
        .post(LASTFM_BASE_URL)
        .send_form(&form)
        .map_err(|e| match e {
            ureq::Error::Status(code, r) => {
                let txt = r.into_string().unwrap_or_default();
                if let Ok(v) = serde_json::from_str::<Value>(&txt)
                    && let Some(msg) = v.get("message").and_then(|m| m.as_str())
                {
                    return format!("Last.fm error ({code}): {msg}");
                }
                format!("Last.fm HTTP {code}")
            }
            other => format!("Last.fm network error: {other}"),
        })?;
    let val: Value = resp
        .into_json()
        .map_err(|e| format!("Invalid Last.fm JSON: {e}"))?;
    if let Some(err_code) = val.get("error").and_then(|v| v.as_i64()) {
        let msg = val
            .get("message")
            .and_then(|v| v.as_str())
            .unwrap_or("Unknown Last.fm error");
        return Err(format!("Last.fm error {err_code}: {msg}"));
    }
    Ok(val)
}

pub fn lastfm_request_auth_token(db: &LibraryDb) -> Result<Value, String> {
    let api_key = db
        .get_setting("lastfm_api_key")?
        .filter(|s| !s.is_empty())
        .ok_or_else(|| "Configure your Last.fm API key first.".to_string())?;
    let secret = db
        .get_setting("lastfm_shared_secret")?
        .filter(|s| !s.is_empty())
        .ok_or_else(|| "Configure your Last.fm shared secret first.".to_string())?;
    let data = lastfm_post(&[("method", "auth.getToken")], &api_key, &secret)?;
    let token = data
        .get("token")
        .and_then(|v| v.as_str())
        .ok_or_else(|| "Last.fm did not return an auth token.".to_string())?;
    db.set_setting("lastfm_pending_token", token)?;
    let auth_url = format!(
        "https://www.last.fm/api/auth/?api_key={}&token={}",
        percent_encode(&api_key),
        percent_encode(token)
    );
    Ok(json!({ "token": token, "auth_url": auth_url }))
}

pub fn lastfm_exchange_session(db: &LibraryDb, token_opt: Option<&str>) -> Result<Value, String> {
    let api_key = db
        .get_setting("lastfm_api_key")?
        .filter(|s| !s.is_empty())
        .ok_or_else(|| "Last.fm API key missing.".to_string())?;
    let secret = db
        .get_setting("lastfm_shared_secret")?
        .filter(|s| !s.is_empty())
        .ok_or_else(|| "Last.fm shared secret missing.".to_string())?;
    let token = match token_opt.filter(|s| !s.trim().is_empty()) {
        Some(t) => t.trim().to_string(),
        None => db
            .get_setting("lastfm_pending_token")?
            .filter(|s| !s.is_empty())
            .ok_or_else(|| "Start Last.fm authorization first.".to_string())?,
    };
    let data = lastfm_post(
        &[("method", "auth.getSession"), ("token", &token)],
        &api_key,
        &secret,
    )?;
    let session = data
        .get("session")
        .ok_or_else(|| "Last.fm session missing in response.".to_string())?;
    let sk = session
        .get("key")
        .and_then(|v| v.as_str())
        .ok_or_else(|| "Last.fm session key missing.".to_string())?;
    let name = session
        .get("name")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_string();
    db.set_setting("lastfm_session_key", sk)?;
    db.set_setting("lastfm_username", &name)?;
    db.set_setting("lastfm_connected", "true")?;
    db.delete_setting("lastfm_pending_token")?;
    Ok(json!({ "connected": true, "username": name }))
}

pub fn disconnect_lastfm(db: &LibraryDb) -> Result<Value, String> {
    db.delete_setting("lastfm_session_key")?;
    db.delete_setting("lastfm_username")?;
    db.delete_setting("lastfm_pending_token")?;
    db.set_setting("lastfm_connected", "false")?;
    Ok(json!({ "connected": false }))
}

pub fn submit_lastfm(
    db: &LibraryDb,
    title: &str,
    artist: &str,
    album: &str,
    duration_ms: i64,
    now_playing: bool,
    timestamp_sec: Option<i64>,
) -> Result<Value, String> {
    let api_key = db
        .get_setting("lastfm_api_key")?
        .filter(|s| !s.is_empty())
        .ok_or_else(|| "Last.fm API key missing".to_string())?;
    let secret = db
        .get_setting("lastfm_shared_secret")?
        .filter(|s| !s.is_empty())
        .ok_or_else(|| "Last.fm secret missing".to_string())?;
    let sk = db
        .get_setting("lastfm_session_key")?
        .filter(|s| !s.is_empty())
        .ok_or_else(|| "Last.fm not connected".to_string())?;
    let dur_str = (duration_ms.max(0) / 1000).to_string();
    let ts_str = timestamp_sec
        .unwrap_or_else(|| Utc::now().timestamp())
        .to_string();

    let mut fields = vec![
        ("sk", sk.as_str()),
        ("artist", artist),
        ("track", title),
    ];
    if !album.trim().is_empty() {
        fields.push(("album", album));
    }
    if now_playing {
        fields.push(("method", "track.updateNowPlaying"));
        if duration_ms > 0 {
            fields.push(("duration", &dur_str));
        }
    } else {
        fields.push(("method", "track.scrobble"));
        fields.push(("timestamp", &ts_str));
        if duration_ms > 0 {
            fields.push(("duration", &dur_str));
        }
    }
    let data = lastfm_post(&fields, &api_key, &secret)?;
    Ok(json!({ "ok": true, "response": data }))
}

// --- Spotify ---

pub fn spotify_save_session(
    db: &LibraryDb,
    cookie_raw: &str,
    username_opt: Option<&str>,
    auto_update_playlists: Option<bool>,
    sync_likes: Option<bool>,
) -> Result<Value, String> {
    let cookie = cookie_raw.trim();
    if cookie.is_empty() {
        return Err("Spotify session cookie cannot be empty.".to_string());
    }
    db.set_setting("spotify_cookie", cookie)?;
    db.set_setting("spotify_connected", "true")?;
    if let Some(u) = username_opt {
        db.set_setting("spotify_username", u.trim())?;
    }
    if let Some(v) = auto_update_playlists {
        db.set_setting("spotify_auto_update_playlists", if v { "true" } else { "false" })?;
    }
    if let Some(v) = sync_likes {
        db.set_setting("spotify_sync_likes", if v { "true" } else { "false" })?;
    }
    Ok(json!({ "connected": true }))
}

pub fn spotify_update_flags(
    db: &LibraryDb,
    auto_update_playlists: Option<bool>,
    sync_likes: Option<bool>,
) -> Result<Value, String> {
    if let Some(v) = auto_update_playlists {
        db.set_setting("spotify_auto_update_playlists", if v { "true" } else { "false" })?;
    }
    if let Some(v) = sync_likes {
        db.set_setting("spotify_sync_likes", if v { "true" } else { "false" })?;
    }
    Ok(json!({ "updated": true }))
}

pub fn spotify_disconnect(db: &LibraryDb) -> Result<Value, String> {
    db.delete_setting("spotify_cookie")?;
    db.delete_setting("spotify_username")?;
    db.set_setting("spotify_connected", "false")?;
    db.set_setting("spotify_auto_update_playlists", "false")?;
    db.set_setting("spotify_sync_likes", "false")?;
    Ok(json!({ "connected": false }))
}

// --- YouTube Music ---

pub fn ytm_save_session(
    db: &LibraryDb,
    cookies_json: &str,
    visitor_data: Option<&str>,
    client_version: Option<&str>,
    username: Option<&str>,
) -> Result<Value, String> {
    let trimmed = cookies_json.trim();
    if trimmed.is_empty() {
        return Err("YouTube Music session cookies cannot be empty.".to_string());
    }
    db.set_setting("ytm_cookies_json", trimmed)?;
    db.set_setting("ytm_connected", "true")?;
    if let Some(v) = visitor_data {
        db.set_setting("ytm_visitor_data", v.trim())?;
    }
    if let Some(v) = client_version {
        db.set_setting("ytm_client_version", v.trim())?;
    }
    if let Some(u) = username {
        db.set_setting("ytm_username", u.trim())?;
    }
    Ok(json!({ "connected": true }))
}

pub fn ytm_disconnect(db: &LibraryDb) -> Result<Value, String> {
    db.delete_setting("ytm_cookies_json")?;
    db.delete_setting("ytm_visitor_data")?;
    db.delete_setting("ytm_client_version")?;
    db.delete_setting("ytm_username")?;
    db.set_setting("ytm_connected", "false")?;
    Ok(json!({ "connected": false }))
}

// --- Combined Scrobble ---

pub fn scrobble_event(
    db: &LibraryDb,
    title: &str,
    artist: &str,
    album: &str,
    duration_ms: i64,
    now_playing: bool,
    timestamp_sec: Option<i64>,
) -> Result<Value, String> {
    let status = accounts_status(db)?;
    let lb = if status.listenbrainz_connected {
        match submit_listenbrainz(db, title, artist, album, duration_ms, now_playing, timestamp_sec) {
            Ok(_) => "ok".to_string(),
            Err(e) => e,
        }
    } else {
        "skipped".to_string()
    };
    let lf = if status.lastfm_connected && status.lastfm_has_api_keys {
        match submit_lastfm(db, title, artist, album, duration_ms, now_playing, timestamp_sec) {
            Ok(_) => "ok".to_string(),
            Err(e) => e,
        }
    } else {
        "skipped".to_string()
    };
    Ok(json!({ "listenbrainz": lb, "lastfm": lf }))
}

// --- Minimal Pure-Rust Crypto & Encoding Helpers (zero extra crates) ---

pub fn hmac_sha256_hex(key: &[u8], msg: &[u8]) -> String {
    const BLOCK_SIZE: usize = 64;
    let mut k = [0u8; BLOCK_SIZE];
    if key.len() > BLOCK_SIZE {
        let hash = Sha256::digest(key);
        k[..32].copy_from_slice(&hash);
    } else {
        k[..key.len()].copy_from_slice(key);
    }
    let mut ipad = [0x36u8; BLOCK_SIZE];
    let mut opad = [0x5cu8; BLOCK_SIZE];
    for i in 0..BLOCK_SIZE {
        ipad[i] ^= k[i];
        opad[i] ^= k[i];
    }
    let mut inner = Sha256::new();
    inner.update(ipad);
    inner.update(msg);
    let inner_hash = inner.finalize();

    let mut outer = Sha256::new();
    outer.update(opad);
    outer.update(inner_hash);
    bytes_to_hex(&outer.finalize())
}

pub fn bytes_to_hex(bytes: &[u8]) -> String {
    let mut out = String::with_capacity(bytes.len() * 2);
    for b in bytes {
        out.push_str(&format!("{b:02x}"));
    }
    out
}

pub fn percent_encode(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    for b in input.bytes() {
        match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => {
                out.push(b as char);
            }
            _ => out.push_str(&format!("%{b:02X}")),
        }
    }
    out
}

pub fn base64_encode(input: &[u8]) -> String {
    const TABLE: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let mut out = String::with_capacity(input.len().div_ceil(3) * 4);
    for chunk in input.chunks(3) {
        let b0 = chunk[0] as u32;
        let b1 = if chunk.len() > 1 { chunk[1] as u32 } else { 0 };
        let b2 = if chunk.len() > 2 { chunk[2] as u32 } else { 0 };
        let n = (b0 << 16) | (b1 << 8) | b2;
        out.push(TABLE[((n >> 18) & 63) as usize] as char);
        out.push(TABLE[((n >> 12) & 63) as usize] as char);
        if chunk.len() > 1 {
            out.push(TABLE[((n >> 6) & 63) as usize] as char);
        } else {
            out.push('=');
        }
        if chunk.len() > 2 {
            out.push(TABLE[(n & 63) as usize] as char);
        } else {
            out.push('=');
        }
    }
    out
}

/// RFC 1321 MD5 implementation (used strictly for Last.fm api_sig and Subsonic token auth).
pub fn md5_hex(data: &[u8]) -> String {
    const S: [u32; 64] = [
        7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22,
        5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20,
        4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23,
        6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21,
    ];
    const K: [u32; 64] = [
        0xd76aa478, 0xe8c7b756, 0x242070db, 0xc1bdceee, 0xf57c0faf, 0x4787c62a, 0xa8304613, 0xfd469501,
        0x698098d8, 0x8b44f7af, 0xffff5bb1, 0x895cd7be, 0x6b901122, 0xfd987193, 0xa679438e, 0x49b40821,
        0xf61e2562, 0xc040b340, 0x265e5a51, 0xe9b6c7aa, 0xd62f105d, 0x02441453, 0xd8a1e681, 0xe7d3fbc8,
        0x21e1cde6, 0xc33707d6, 0xf4d50d87, 0x455a14ed, 0xa9e3e905, 0xfcefa3f8, 0x676f02d9, 0x8d2a4c8a,
        0xfffa3942, 0x8771f681, 0x6d9d6122, 0xfde5380c, 0xa4beea44, 0x4bdecfa9, 0xf6bb4b60, 0xbebfbc70,
        0x289b7ec6, 0xeaa127fa, 0xd4ef3085, 0x04881d05, 0xd9d4d039, 0xe6db99e5, 0x1fa27cf8, 0xc4ac5665,
        0xf4292244, 0x432aff97, 0xab9423a7, 0xfc93a039, 0x655b59c3, 0x8f0ccc92, 0xffeff47d, 0x85845dd1,
        0x6fa87e4f, 0xfe2ce6e0, 0xa3014314, 0x4e0811a1, 0xf7537e82, 0xbd3af235, 0x2ad7d2bb, 0xeb86d391,
    ];

    let mut a0: u32 = 0x67452301;
    let mut b0: u32 = 0xefcdab89;
    let mut c0: u32 = 0x98badcfe;
    let mut d0: u32 = 0x10325476;

    let mut buf = data.to_vec();
    let bit_len = (data.len() as u64).wrapping_mul(8);
    buf.push(0x80);
    while buf.len() % 64 != 56 {
        buf.push(0);
    }
    buf.extend_from_slice(&bit_len.to_le_bytes());

    for chunk in buf.chunks_exact(64) {
        let mut m = [0u32; 16];
        for i in 0..16 {
            m[i] = u32::from_le_bytes([
                chunk[i * 4],
                chunk[i * 4 + 1],
                chunk[i * 4 + 2],
                chunk[i * 4 + 3],
            ]);
        }
        let (mut a, mut b, mut c, mut d) = (a0, b0, c0, d0);
        for i in 0..64 {
            let (f, g) = match i {
                0..=15 => ((b & c) | (!b & d), i),
                16..=31 => ((d & b) | (!d & c), (5 * i + 1) % 16),
                32..=47 => (b ^ c ^ d, (3 * i + 5) % 16),
                _ => (c ^ (b | !d), (7 * i) % 16),
            };
            let tmp = d;
            d = c;
            c = b;
            let sum = a.wrapping_add(f).wrapping_add(K[i]).wrapping_add(m[g]);
            b = b.wrapping_add(sum.rotate_left(S[i]));
            a = tmp;
        }
        a0 = a0.wrapping_add(a);
        b0 = b0.wrapping_add(b);
        c0 = c0.wrapping_add(c);
        d0 = d0.wrapping_add(d);
    }
    let mut out = [0u8; 16];
    out[0..4].copy_from_slice(&a0.to_le_bytes());
    out[4..8].copy_from_slice(&b0.to_le_bytes());
    out[8..12].copy_from_slice(&c0.to_le_bytes());
    out[12..16].copy_from_slice(&d0.to_le_bytes());
    bytes_to_hex(&out)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn md5_matches_rfc1321_vectors() {
        assert_eq!(md5_hex(b""), "d41d8cd98f00b204e9800998ecf8427e");
        assert_eq!(md5_hex(b"abc"), "900150983cd24fb0d6963f7d28e17f72");
        assert_eq!(
            md5_hex(b"message digest"),
            "f96b697d7cb7938d525a2f31aaf161d0"
        );
    }

    #[test]
    fn lastfm_signature_sorts_and_skips_format() {
        let mut p = BTreeMap::new();
        p.insert("method".to_string(), "auth.getToken".to_string());
        p.insert("api_key".to_string(), "key123".to_string());
        p.insert("format".to_string(), "json".to_string());
        let expected = md5_hex(b"api_keykey123methodauth.getTokensecret");
        assert_eq!(lastfm_sign(&p, "secret"), expected);
    }

    #[test]
    fn accounts_status_never_fabricates_usernames() {
        let db = LibraryDb::open(":memory:").unwrap();
        let st = accounts_status(&db).unwrap();
        assert!(!st.listenbrainz_connected);
        assert!(!st.lastfm_connected);
        assert!(!st.spotify_connected);
        assert!(!st.ytm_connected);
        assert!(st.spotify_username.is_empty());

        spotify_save_session(&db, "sp_dc=realcookie", Some("alice"), Some(true), Some(true)).unwrap();
        let st2 = accounts_status(&db).unwrap();
        assert!(st2.spotify_connected);
        assert_eq!(st2.spotify_username, "alice");
        assert!(st2.spotify_auto_update_playlists);
        assert!(st2.spotify_sync_likes);

        spotify_disconnect(&db).unwrap();
        assert!(!accounts_status(&db).unwrap().spotify_connected);
    }

    #[test]
    fn hmac_sha256_matches_known_vector() {
        assert_eq!(
            hmac_sha256_hex(b"key", b"The quick brown fox jumps over the lazy dog"),
            "f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8"
        );
    }
}
