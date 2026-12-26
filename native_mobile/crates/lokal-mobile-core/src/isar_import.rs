use serde::Deserialize;
use serde_json::Value;
use std::collections::HashMap;
use std::fs;
use std::path::Path;

use crate::db::{LibraryDb, PlayHistoryImportEntry, TrackInput};

const MDBX_MAGIC_56: u64 = 0x59659DBDEF4C11;
const PAGEHDRSZ: usize = 20;
const NODESIZE: usize = 8;
const P_BRANCH: u16 = 0x01;
const P_LEAF: u16 = 0x02;
const P_META: u16 = 0x08;
const P_INVALID: u32 = u32::MAX;
const N_BIG: u8 = 0x01;
const N_TREE: u8 = 0x02;
const NULL_LONG: i64 = i64::MIN;

fn read_u16(buf: &[u8], off: usize) -> Option<u16> {
    Some(u16::from_le_bytes(buf.get(off..off + 2)?.try_into().ok()?))
}
fn read_u32(buf: &[u8], off: usize) -> Option<u32> {
    Some(u32::from_le_bytes(buf.get(off..off + 4)?.try_into().ok()?))
}
fn read_u64(buf: &[u8], off: usize) -> Option<u64> {
    Some(u64::from_le_bytes(buf.get(off..off + 8)?.try_into().ok()?))
}
fn read_i64(buf: &[u8], off: usize) -> Option<i64> {
    Some(i64::from_le_bytes(buf.get(off..off + 8)?.try_into().ok()?))
}
fn read_u24(buf: &[u8], off: usize) -> Option<usize> {
    let b = buf.get(off..off + 3)?;
    Some((b[0] as usize) | ((b[1] as usize) << 8) | ((b[2] as usize) << 16))
}

struct MdbxReader<'a> {
    data: &'a [u8],
    page_size: usize,
    main_root: u32,
}

impl<'a> MdbxReader<'a> {
    fn open(data: &'a [u8]) -> Result<Self, String> {
        if data.len() < 512 {
            return Err("Isar file too small".to_string());
        }
        let magic0 = read_u64(data, PAGEHDRSZ).ok_or("Missing meta magic")?;
        if (magic0 >> 8) != MDBX_MAGIC_56 {
            return Err("Not a valid MDBX/Isar v3 file".to_string());
        }
        let page_size = read_u32(data, PAGEHDRSZ + 44).ok_or("Missing page_size")? as usize;
        if !(256..=65536).contains(&page_size) || !page_size.is_power_of_two() {
            return Err(format!("Invalid MDBX page size: {page_size}"));
        }

        let mut best: Option<(u64, u32)> = None;
        for meta_idx in 0..3usize {
            let base = meta_idx * page_size;
            if base + PAGEHDRSZ + 184 > data.len() {
                continue;
            }
            let flags = read_u16(data, base + 10).unwrap_or(0);
            if (flags & P_META) == 0 {
                continue;
            }
            let m = base + PAGEHDRSZ;
            let magic = read_u64(data, m).unwrap_or(0);
            if (magic >> 8) != MDBX_MAGIC_56 {
                continue;
            }
            let txnid_a = read_u64(data, m + 8).unwrap_or(0);
            let txnid_b = read_u64(data, m + 176).unwrap_or(0);
            if txnid_a == 0 || txnid_a != txnid_b {
                continue;
            }
            let root = read_u32(data, m + 96).unwrap_or(P_INVALID);
            if best.map(|(best_txn, _)| txnid_a > best_txn).unwrap_or(true) {
                best = Some((txnid_a, root));
            }
        }

        let (_, main_root) = best.ok_or("No committed MDBX meta page found")?;
        Ok(Self { data, page_size, main_root })
    }

    fn page(&self, pgno: u32) -> Option<&'a [u8]> {
        let start = (pgno as usize).checked_mul(self.page_size)?;
        let end = start.checked_add(self.page_size)?;
        self.data.get(start..end)
    }

    fn scan_tree(&self, root: u32, mut visit: impl FnMut(&'a [u8], &'a [u8], u8)) {
        if root == P_INVALID {
            return;
        }
        let mut stack = vec![root];
        let mut guard = 0usize;
        while let Some(pgno) = stack.pop() {
            guard += 1;
            if guard > 250_000 {
                break;
            }
            let Some(page) = self.page(pgno) else { continue };
            let flags = read_u16(page, 10).unwrap_or(0);
            let lower = read_u16(page, 12).unwrap_or(0) as usize;
            let num_keys = lower >> 1;

            if (flags & P_BRANCH) != 0 {
                // Push children in reverse so left-to-right order is preserved
                for i in (0..num_keys).rev() {
                    let Some(entry_off) = read_u16(page, PAGEHDRSZ + i * 2) else { continue };
                    let node_off = PAGEHDRSZ + (entry_off as usize);
                    if let Some(child_pgno) = read_u32(page, node_off) {
                        stack.push(child_pgno);
                    }
                }
            } else if (flags & P_LEAF) != 0 {
                for i in 0..num_keys {
                    let Some(entry_off) = read_u16(page, PAGEHDRSZ + i * 2) else { continue };
                    let node_off = PAGEHDRSZ + (entry_off as usize);
                    let Some(dsize) = read_u32(page, node_off) else { continue };
                    let Some(&nflags) = page.get(node_off + 4) else { continue };
                    let Some(ksize) = read_u16(page, node_off + 6) else { continue };
                    let key_start = node_off + NODESIZE;
                    let key_end = key_start + (ksize as usize);
                    let Some(key) = page.get(key_start..key_end) else { continue };

                    let val = if (nflags & N_BIG) != 0 {
                        let Some(ov_pgno) = read_u32(page, key_end) else { continue };
                        let Some(ov_start) = (ov_pgno as usize).checked_mul(self.page_size) else { continue };
                        let data_start = ov_start + PAGEHDRSZ;
                        let Some(data_end) = data_start.checked_add(dsize as usize) else { continue };
                        match self.data.get(data_start..data_end) {
                            Some(s) => s,
                            None => continue,
                        }
                    } else {
                        let Some(val_end) = key_end.checked_add(dsize as usize) else { continue };
                        match page.get(key_end..val_end) {
                            Some(s) => s,
                            None => continue,
                        }
                    };
                    visit(key, val, nflags);
                }
            }
        }
    }

    fn named_db_roots(&self) -> HashMap<String, u32> {
        let mut out = HashMap::new();
        self.scan_tree(self.main_root, |key, val, nflags| {
            if (nflags & N_TREE) != 0 && val.len() >= 12 {
                if let (Ok(name), Some(root)) = (std::str::from_utf8(key), read_u32(val, 8)) {
                    out.insert(name.to_string(), root);
                }
            }
        });
        out
    }
}

#[derive(Debug, Deserialize)]
struct IsarPropertySchema {
    name: Option<String>,
    #[serde(rename = "type")]
    data_type: String,
}

#[derive(Debug, Deserialize)]
struct IsarCollectionSchema {
    name: String,
    #[serde(default)]
    properties: Vec<IsarPropertySchema>,
}

fn isar_static_size(dt: &str) -> usize {
    match dt {
        "Bool" | "Byte" => 1,
        "Int" | "Float" => 4,
        "Long" | "Double" | "DateTime" => 8,
        _ => 3,
    }
}

fn compute_offsets(schema: &IsarCollectionSchema) -> HashMap<String, usize> {
    let mut map = HashMap::new();
    let mut off = 2usize;
    for p in &schema.properties {
        if let Some(name) = &p.name {
            map.insert(name.clone(), off);
        }
        off += isar_static_size(&p.data_type);
    }
    map
}

struct IsarObj<'a> {
    buf: &'a [u8],
    static_size: usize,
}

impl<'a> IsarObj<'a> {
    fn new(buf: &'a [u8]) -> Option<Self> {
        let static_size = read_u16(buf, 0)? as usize;
        if static_size > buf.len() {
            return None;
        }
        Some(Self { buf, static_size })
    }

    fn read_long(&self, off: usize) -> Option<i64> {
        if off + 8 > self.static_size {
            return None;
        }
        let v = read_i64(self.buf, off)?;
        if v == NULL_LONG { None } else { Some(v) }
    }

    fn read_string(&self, off: usize) -> Option<String> {
        if off + 3 > self.static_size {
            return None;
        }
        let dyn_off = read_u24(self.buf, off)?;
        if dyn_off == 0 || dyn_off + 3 > self.buf.len() {
            return None;
        }
        let len = read_u24(self.buf, dyn_off)?;
        let start = dyn_off + 3;
        let end = start.checked_add(len)?;
        let bytes = self.buf.get(start..end)?;
        Some(String::from_utf8_lossy(bytes).into_owned())
    }
}

fn decode_isar_id(key: &[u8]) -> Option<i64> {
    let raw = u64::from_le_bytes(key.try_into().ok()?);
    Some((raw as i64) ^ (1i64 << 63))
}

#[derive(Debug, Clone)]
#[allow(dead_code)]
struct IsarSong {
    file_path: String,
    title: String,
    artist: String,
    album: String,
    genre: String,
    duration_ms: i64,
    artwork_uri: Option<String>,
    codec: String,
    year: i32,
}

pub fn import_flutter_isar_history(
    db: &mut LibraryDb,
    isar_path: &str,
) -> Result<serde_json::Value, String> {
    let path = Path::new(isar_path);
    if !path.is_file() {
        return Ok(serde_json::json!({
            "found": false,
            "songs_read": 0,
            "history_imported": 0
        }));
    }
    let bytes = fs::read(path).map_err(|e| format!("Failed reading Isar file: {e}"))?;
    let reader = MdbxReader::open(&bytes)?;
    let roots = reader.named_db_roots();

    let mut schemas: HashMap<String, HashMap<String, usize>> = HashMap::new();
    if let Some(&info_root) = roots.get("_info") {
        reader.scan_tree(info_root, |_k, v, _f| {
            if let Ok(col) = serde_json::from_slice::<IsarCollectionSchema>(v) {
                let offsets = compute_offsets(&col);
                schemas.insert(col.name, offsets);
            }
        });
    }

    // 1. Read SongEntity map (song_id -> IsarSong)
    let mut songs_by_id: HashMap<i64, IsarSong> = HashMap::new();
    if let (Some(&song_root), Some(offs)) = (roots.get("SongEntity"), schemas.get("SongEntity")) {
        let o_path = offs.get("filePath").copied();
        let o_title = offs.get("title").copied();
        let o_artist = offs.get("artist").copied();
        let o_album = offs.get("album").copied();
        let o_genre = offs.get("genre").copied();
        let o_dur = offs.get("durationMs").copied();
        let o_art = offs.get("albumArtPath").copied();
        let o_codec = offs.get("fileType").copied();
        let o_year = offs.get("year").copied();

        reader.scan_tree(song_root, |k, v, _| {
            let Some(sid) = decode_isar_id(k) else { return };
            let Some(obj) = IsarObj::new(v) else { return };
            let file_path = o_path.and_then(|o| obj.read_string(o)).unwrap_or_default();
            let title = o_title.and_then(|o| obj.read_string(o)).unwrap_or_default();
            if title.is_empty() && file_path.is_empty() {
                return;
            }
            let artist = o_artist.and_then(|o| obj.read_string(o)).unwrap_or_else(|| "Unknown Artist".to_string());
            let album = o_album.and_then(|o| obj.read_string(o)).unwrap_or_default();
            let genre = o_genre.and_then(|o| obj.read_string(o)).unwrap_or_default();
            let duration_ms = o_dur.and_then(|o| obj.read_long(o)).unwrap_or(0).max(0);
            let artwork_uri = o_art.and_then(|o| obj.read_string(o)).filter(|s| !s.is_empty());
            let codec = o_codec.and_then(|o| obj.read_string(o)).unwrap_or_else(|| "audio".to_string());
            let year = o_year.and_then(|o| obj.read_long(o)).unwrap_or(0) as i32;
            songs_by_id.insert(
                sid,
                IsarSong {
                    file_path,
                    title: if title.is_empty() { "Unknown Track".to_string() } else { title },
                    artist: if artist.is_empty() { "Unknown Artist".to_string() } else { artist },
                    album,
                    genre,
                    duration_ms,
                    artwork_uri,
                    codec,
                    year,
                },
            );
        });
    }

    // Build lookup of existing native tracks by URI and normalized (artist, title) so imported plays link cleanly
    let mut existing_by_uri: HashMap<String, String> = HashMap::new();
    let mut existing_by_meta: HashMap<(String, String), String> = HashMap::new();
    if let Ok(native_tracks) = db.list_tracks(100_000, 0) {
        for t in native_tracks {
            existing_by_uri.insert(t.uri.clone(), t.id.clone());
            existing_by_meta.insert((t.artist.to_ascii_lowercase(), t.title.to_ascii_lowercase()), t.id);
        }
    }

    let tracks_to_upsert: Vec<TrackInput> = Vec::new();
    let mut history_entries: Vec<PlayHistoryImportEntry> = Vec::new();
    let mut seen_event_ids = std::collections::HashSet::new();

    // 2. Read RecentlyPlayedEntity (ALL entries, preserving exact playedAt microseconds -> ms!)
    if let (Some(&rp_root), Some(offs)) = (roots.get("RecentlyPlayedEntity"), schemas.get("RecentlyPlayedEntity")) {
        let o_event = offs.get("eventId").copied();
        let o_listened = offs.get("listenedMs").copied();
        let o_played = offs.get("playedAt").copied();
        let o_song_id = offs.get("songId").copied();

        reader.scan_tree(rp_root, |_k, v, _| {
            let Some(obj) = IsarObj::new(v) else { return };
            let Some(sid) = o_song_id.and_then(|o| obj.read_long(o)) else { return };
            let Some(played_us) = o_played.and_then(|o| obj.read_long(o)) else { return };
            let played_ms = played_us / 1000;
            if played_ms <= 0 {
                return;
            }
            if let Some(eid) = o_event.and_then(|o| obj.read_string(o)).filter(|s| !s.is_empty()) {
                seen_event_ids.insert(eid);
            }
            let Some(song) = songs_by_id.get(&sid) else { return };
            let listened_ms = o_listened
                .and_then(|o| obj.read_long(o))
                .filter(|&m| m > 0)
                .unwrap_or_else(|| if song.duration_ms > 0 { song.duration_ms } else { 180_000 });

            let resolved_id = existing_by_uri
                .get(&song.file_path)
                .or_else(|| existing_by_meta.get(&(song.artist.to_ascii_lowercase(), song.title.to_ascii_lowercase())))
                .cloned()
                .unwrap_or_else(|| {
                    if !song.file_path.is_empty() {
                        song.file_path.clone()
                    } else {
                        format!("flutter_song:{sid}")
                    }
                });

            history_entries.push(PlayHistoryImportEntry {
                track_id: resolved_id,
                title: song.title.clone(),
                artist: song.artist.clone(),
                duration_played_ms: listened_ms,
                played_at_ms: played_ms,
            });
        });
    }

    // 3. Read PlayEventEntity (desktop/online/cross-device plays not already in RecentlyPlayedEntity)
    if let (Some(&pe_root), Some(offs)) = (roots.get("PlayEventEntity"), schemas.get("PlayEventEntity")) {
        let o_event = offs.get("eventId").copied();
        let o_ms = offs.get("msPlayed").copied();
        let o_played = offs.get("playedAt").copied();
        let o_track_json = offs.get("trackJson").copied();
        let o_track_key = offs.get("trackKey").copied();

        reader.scan_tree(pe_root, |_k, v, _| {
            let Some(obj) = IsarObj::new(v) else { return };
            if let Some(eid) = o_event.and_then(|o| obj.read_string(o)).filter(|s| !s.is_empty()) {
                if !seen_event_ids.insert(eid) {
                    return;
                }
            }
            let Some(played_ms) = o_played.and_then(|o| obj.read_long(o)) else { return };
            if played_ms <= 0 {
                return;
            }
            let listened_ms = o_ms.and_then(|o| obj.read_long(o)).unwrap_or(30_000).max(1_000);
            let raw_json = o_track_json.and_then(|o| obj.read_string(o)).unwrap_or_default();
            let Ok(tj) = serde_json::from_str::<Value>(&raw_json) else { return };
            let title = tj.get("title").and_then(|x| x.as_str()).unwrap_or("").trim();
            let artist = tj.get("artist").and_then(|x| x.as_str()).unwrap_or("").trim();
            if title.is_empty() {
                return;
            }
            let tkey = o_track_key.and_then(|o| obj.read_string(o)).unwrap_or_else(|| format!("{artist}|{title}"));

            // Never insert synthetic history-only events into the playable `tracks` table;
            // `play_history` stores title/artist directly and links to real library tracks when present.
            let resolved_id = existing_by_meta
                .get(&(artist.to_ascii_lowercase(), title.to_ascii_lowercase()))
                .cloned()
                .unwrap_or_else(|| format!("flutter_event:{tkey}"));

            history_entries.push(PlayHistoryImportEntry {
                track_id: resolved_id,
                title: title.to_string(),
                artist: if artist.is_empty() { "Unknown Artist".to_string() } else { artist.to_string() },
                duration_played_ms: listened_ms,
                played_at_ms: played_ms,
            });
        });
    }

    let _ = (&existing_by_uri, &tracks_to_upsert);
    let imported = db.import_play_history_batch(&history_entries)?;

    Ok(serde_json::json!({
        "found": true,
        "songs_read": songs_by_id.len(),
        "history_candidates": history_entries.len(),
        "history_imported": imported
    }))
}

fn norm_match_token(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    for ch in s.trim().to_ascii_lowercase().chars() {
        if ch.is_alphanumeric() {
            out.push(ch);
        } else if ch.is_whitespace() && !out.ends_with(' ') {
            out.push(' ');
        }
    }
    out.trim().to_string()
}

fn file_stem_norm(path: &str) -> String {
    let clean = path.replace('\\', "/");
    let fname = clean.rsplit('/').next().unwrap_or(&clean);
    let stem = fname.rsplit_once('.').map(|(a, _)| a).unwrap_or(fname);
    norm_match_token(stem)
}

fn primary_artist_norm(artist: &str) -> String {
    let lower = artist.to_ascii_lowercase();
    let head = lower
        .split([',', '&', ';'])
        .next()
        .unwrap_or(&lower)
        .split(" feat.")
        .next()
        .unwrap_or(&lower)
        .split(" ft.")
        .next()
        .unwrap_or(&lower);
    norm_match_token(head)
}

/// Resolves Flutter `playlists` JSON (whose `songIds` are Isar integer IDs, file paths, or snapshot keys)
/// against native SQLite library tracks using `flick_player.isar`, optional auto-backup `songs`, and `songSnapshots`.
/// Populates existing empty playlists in-place by name (no duplicates).
pub fn import_flutter_playlists(
    db: &mut LibraryDb,
    playlists_json: &str,
    isar_path: Option<&str>,
    backup_songs_json: Option<&str>,
) -> Result<Value, String> {
    let playlists_val: Value = serde_json::from_str(playlists_json)
        .map_err(|e| format!("Invalid playlists JSON: {e}"))?;
    let Some(playlists_arr) = playlists_val.as_array() else {
        return Ok(serde_json::json!({ "playlists_processed": 0, "tracks_linked": 0 }));
    };

    // 1. Collect Flutter song metadata keyed by stringified ID (from Isar + backup songs)
    #[derive(Clone)]
    struct FlutterSongMeta {
        file_path: String,
        title: String,
        artist: String,
    }
    let mut flutter_songs: HashMap<String, FlutterSongMeta> = HashMap::new();

    if let Some(p) = isar_path {
        let path = Path::new(p);
        if path.is_file() {
            if let Ok(bytes) = fs::read(path) {
                if let Ok(reader) = MdbxReader::open(&bytes) {
                    let roots = reader.named_db_roots();
                    let mut schemas: HashMap<String, HashMap<String, usize>> = HashMap::new();
                    if let Some(&info_root) = roots.get("_info") {
                        reader.scan_tree(info_root, |_k, v, _f| {
                            if let Ok(col) = serde_json::from_slice::<IsarCollectionSchema>(v) {
                                let offs = compute_offsets(&col);
                                schemas.insert(col.name, offs);
                            }
                        });
                    }
                    if let (Some(&song_root), Some(offs)) = (roots.get("SongEntity"), schemas.get("SongEntity")) {
                        let o_path = offs.get("filePath").copied();
                        let o_title = offs.get("title").copied();
                        let o_artist = offs.get("artist").copied();
                        reader.scan_tree(song_root, |k, v, _| {
                            let Some(sid) = decode_isar_id(k) else { return };
                            let Some(obj) = IsarObj::new(v) else { return };
                            let file_path = o_path.and_then(|o| obj.read_string(o)).unwrap_or_default();
                            let title = o_title.and_then(|o| obj.read_string(o)).unwrap_or_default();
                            let artist = o_artist.and_then(|o| obj.read_string(o)).unwrap_or_default();
                            if !title.is_empty() || !file_path.is_empty() {
                                let meta = FlutterSongMeta { file_path: file_path.clone(), title, artist };
                                flutter_songs.insert(sid.to_string(), meta.clone());
                                if !file_path.is_empty() {
                                    flutter_songs.insert(file_path, meta);
                                }
                            }
                        });
                    }
                }
            }
        }
    }

    if let Some(raw_songs) = backup_songs_json {
        if let Ok(Value::Array(arr)) = serde_json::from_str::<Value>(raw_songs) {
            for s in arr {
                let sid = s.get("id").map(|v| match v {
                    Value::String(st) => st.clone(),
                    Value::Number(n) => n.to_string(),
                    _ => String::new(),
                }).unwrap_or_default();
                let file_path = s.get("filePath").and_then(|v| v.as_str()).unwrap_or("").to_string();
                let title = s.get("title").and_then(|v| v.as_str()).unwrap_or("").to_string();
                let artist = s.get("artist").and_then(|v| v.as_str()).unwrap_or("").to_string();
                if !title.is_empty() || !file_path.is_empty() {
                    let meta = FlutterSongMeta { file_path: file_path.clone(), title, artist };
                    if !sid.is_empty() {
                        flutter_songs.entry(sid).or_insert_with(|| meta.clone());
                    }
                    if !file_path.is_empty() {
                        flutter_songs.entry(file_path).or_insert(meta);
                    }
                }
            }
        }
    }

    // 2. Index all real native tracks in SQLite
    let native_tracks = db.list_all_tracks_unfiltered()?;
    if native_tracks.is_empty() {
        return Ok(serde_json::json!({ "playlists_processed": 0, "tracks_linked": 0, "library_empty": true }));
    }

    let mut by_id: HashMap<String, String> = HashMap::new();
    let mut by_uri: HashMap<String, String> = HashMap::new();
    let mut by_artist_title: HashMap<(String, String), String> = HashMap::new();
    let mut by_primary_title: HashMap<(String, String), String> = HashMap::new();
    let mut by_title_counts: HashMap<String, Vec<String>> = HashMap::new();
    let mut by_stem: HashMap<String, String> = HashMap::new();

    for t in &native_tracks {
        by_id.insert(t.id.clone(), t.id.clone());
        by_uri.insert(t.uri.clone(), t.id.clone());
        let nt = norm_match_token(&t.title);
        let na = norm_match_token(&t.artist);
        let npa = primary_artist_norm(&t.artist);
        if !nt.is_empty() {
            if !na.is_empty() {
                by_artist_title.entry((na, nt.clone())).or_insert_with(|| t.id.clone());
            }
            if !npa.is_empty() {
                by_primary_title.entry((npa, nt.clone())).or_insert_with(|| t.id.clone());
            }
            by_title_counts.entry(nt).or_default().push(t.id.clone());
        }
        let stem = file_stem_norm(&t.uri);
        if !stem.is_empty() && !stem.chars().all(|c| c.is_ascii_digit()) {
            by_stem.entry(stem).or_insert_with(|| t.id.clone());
        }
    }

    let resolve_meta = |sid: &str, meta: Option<&FlutterSongMeta>| -> Option<String> {
        if let Some(hit) = by_id.get(sid).or_else(|| by_uri.get(sid)) {
            return Some(hit.clone());
        }
        if let Some(m) = meta {
            if !m.file_path.is_empty() {
                if let Some(hit) = by_uri.get(&m.file_path).or_else(|| by_id.get(&m.file_path)) {
                    return Some(hit.clone());
                }
            }
            let nt = norm_match_token(&m.title);
            let na = norm_match_token(&m.artist);
            let npa = primary_artist_norm(&m.artist);
            if !nt.is_empty() {
                if !na.is_empty() {
                    if let Some(hit) = by_artist_title.get(&(na, nt.clone())) {
                        return Some(hit.clone());
                    }
                }
                if !npa.is_empty() {
                    if let Some(hit) = by_primary_title.get(&(npa, nt.clone())) {
                        return Some(hit.clone());
                    }
                }
                if let Some(list) = by_title_counts.get(&nt) {
                    if list.len() == 1 {
                        return Some(list[0].clone());
                    }
                }
            }
            if !m.file_path.is_empty() {
                let stem = file_stem_norm(&m.file_path);
                if let Some(hit) = by_stem.get(&stem) {
                    return Some(hit.clone());
                }
                if let Some(list) = by_title_counts.get(&stem) {
                    if list.len() == 1 {
                        return Some(list[0].clone());
                    }
                }
            }
        }
        let sid_stem = file_stem_norm(sid);
        if !sid_stem.is_empty() && !sid_stem.chars().all(|c| c.is_ascii_digit()) {
            if let Some(hit) = by_stem.get(&sid_stem) {
                return Some(hit.clone());
            }
            if let Some(list) = by_title_counts.get(&sid_stem) {
                if list.len() == 1 {
                    return Some(list[0].clone());
                }
            }
        }
        None
    };

    // 3. Map existing native playlists by normalized name so empty ones get populated in-place
    let existing_playlists = db.list_playlists()?;
    let mut pl_by_name: HashMap<String, String> = HashMap::new();
    for pl in existing_playlists {
        pl_by_name.insert(pl.name.trim().to_ascii_lowercase(), pl.id);
    }

    let mut playlists_processed = 0usize;
    let mut tracks_linked = 0usize;

    for pl_val in playlists_arr {
        let Some(name) = pl_val.get("name").and_then(|v| v.as_str()).map(|s| s.trim()).filter(|s| !s.is_empty()) else {
            continue;
        };
        let song_ids = pl_val.get("songIds").and_then(|v| v.as_array());
        let snapshots = pl_val.get("songSnapshots").and_then(|v| v.as_object());

        let name_key = name.to_ascii_lowercase();
        let pl_id = if let Some(existing_id) = pl_by_name.get(&name_key) {
            existing_id.clone()
        } else {
            let created = db.create_playlist(name, "")?;
            pl_by_name.insert(name_key, created.id.clone());
            created.id
        };
        playlists_processed += 1;

        if let Some(ids) = song_ids {
            for sid_val in ids {
                let sid = match sid_val {
                    Value::String(s) => s.clone(),
                    Value::Number(n) => n.to_string(),
                    _ => continue,
                };
                if sid.is_empty() {
                    continue;
                }
                let snap_meta = snapshots.and_then(|m| m.get(&sid)).and_then(|s| {
                    let title = s.get("title").and_then(|v| v.as_str()).unwrap_or("").to_string();
                    let artist = s.get("artist").and_then(|v| v.as_str()).unwrap_or("").to_string();
                    let file_path = s.get("filePath").and_then(|v| v.as_str()).unwrap_or("").to_string();
                    if title.is_empty() && file_path.is_empty() {
                        None
                    } else {
                        Some(FlutterSongMeta { file_path, title, artist })
                    }
                });
                let meta_ref = snap_meta.as_ref().or_else(|| flutter_songs.get(&sid));
                if let Some(native_id) = resolve_meta(&sid, meta_ref) {
                    if db.add_track_to_playlist(&pl_id, &native_id).is_ok() {
                        tracks_linked += 1;
                    }
                }
            }
        }
    }

    Ok(serde_json::json!({
        "playlists_processed": playlists_processed,
        "tracks_linked": tracks_linked,
        "library_empty": false
    }))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn put_u16(buf: &mut [u8], off: usize, v: u16) {
        buf[off..off + 2].copy_from_slice(&v.to_le_bytes());
    }
    fn put_u32(buf: &mut [u8], off: usize, v: u32) {
        buf[off..off + 4].copy_from_slice(&v.to_le_bytes());
    }
    fn put_u64(buf: &mut [u8], off: usize, v: u64) {
        buf[off..off + 8].copy_from_slice(&v.to_le_bytes());
    }
    fn put_u24(buf: &mut [u8], off: usize, v: usize) {
        buf[off] = (v & 0xFF) as u8;
        buf[off + 1] = ((v >> 8) & 0xFF) as u8;
        buf[off + 2] = ((v >> 16) & 0xFF) as u8;
    }

    fn build_leaf_page(page_size: usize, pgno: u32, items: &[(&[u8], &[u8], u8)]) -> Vec<u8> {
        let mut p = vec![0u8; page_size];
        put_u16(&mut p, 10, P_LEAF);
        put_u16(&mut p, 12, (items.len() * 2) as u16);
        put_u32(&mut p, 16, pgno);
        let mut cursor = page_size;
        for (i, (k, v, flags)) in items.iter().enumerate() {
            let nlen = NODESIZE + ((k.len() + v.len() + 1) & !1);
            cursor -= nlen;
            put_u16(&mut p, PAGEHDRSZ + i * 2, (cursor - PAGEHDRSZ) as u16);
            put_u32(&mut p, cursor, v.len() as u32);
            p[cursor + 4] = *flags;
            put_u16(&mut p, cursor + 6, k.len() as u16);
            p[cursor + NODESIZE..cursor + NODESIZE + k.len()].copy_from_slice(k);
            p[cursor + NODESIZE + k.len()..cursor + NODESIZE + k.len() + v.len()].copy_from_slice(v);
        }
        put_u16(&mut p, 14, (cursor - PAGEHDRSZ) as u16);
        p
    }

    fn build_tree_val(root: u32) -> [u8; 48] {
        let mut t = [0u8; 48];
        put_u32(&mut t, 8, root);
        t
    }

    fn encode_isar_song(file_path: &str, title: &str, artist: &str) -> Vec<u8> {
        // Schema: filePath(String@2), title(String@5), artist(String@8) -> static_size = 11
        let mut buf = vec![0u8; 11];
        put_u16(&mut buf, 0, 11);
        for (off, s) in [(2usize, file_path), (5, title), (8, artist)] {
            let dyn_off = buf.len();
            put_u24(&mut buf, off, dyn_off);
            let mut hdr = [0u8; 3];
            put_u24(&mut hdr, 0, s.len());
            buf.extend_from_slice(&hdr);
            buf.extend_from_slice(s.as_bytes());
        }
        buf
    }

    fn encode_isar_rp(listened_ms: i64, played_us: i64, song_id: i64) -> Vec<u8> {
        // Schema: listenedMs(Long@2), playedAt(DateTime@10), songId(Long@18) -> static_size = 26
        let mut buf = vec![0u8; 26];
        put_u16(&mut buf, 0, 26);
        buf[2..10].copy_from_slice(&listened_ms.to_le_bytes());
        buf[10..18].copy_from_slice(&played_us.to_le_bytes());
        buf[18..26].copy_from_slice(&song_id.to_le_bytes());
        buf
    }

    #[test]
    fn mdbx_isar_v3_reader_imports_full_history_with_original_timestamps() {
        let ps = 4096usize;
        let mut file = vec![0u8; ps * 7];
        // Page 0: valid meta page pointing main_root = 3
        put_u16(&mut file, 10, P_META);
        put_u64(&mut file, PAGEHDRSZ, (MDBX_MAGIC_56 << 8) + 3);
        put_u64(&mut file, PAGEHDRSZ + 8, 42);
        put_u32(&mut file, PAGEHDRSZ + 44, ps as u32);
        put_u32(&mut file, PAGEHDRSZ + 96, 3);
        put_u64(&mut file, PAGEHDRSZ + 176, 42);

        // Page 3: MAIN_DBI mapping _info -> 4, SongEntity -> 5, RecentlyPlayedEntity -> 6
        let t4 = build_tree_val(4);
        let t5 = build_tree_val(5);
        let t6 = build_tree_val(6);
        let main_p = build_leaf_page(ps, 3, &[
            (b"RecentlyPlayedEntity", &t6, N_TREE),
            (b"SongEntity", &t5, N_TREE),
            (b"_info", &t4, N_TREE),
        ]);
        file[ps * 3..ps * 4].copy_from_slice(&main_p);

        // Page 4: _info schemas
        let song_schema = br#"{"name":"SongEntity","properties":[{"name":"filePath","type":"String"},{"name":"title","type":"String"},{"name":"artist","type":"String"}]}"#;
        let rp_schema = br#"{"name":"RecentlyPlayedEntity","properties":[{"name":"listenedMs","type":"Long"},{"name":"playedAt","type":"DateTime"},{"name":"songId","type":"Long"}]}"#;
        let info_p = build_leaf_page(ps, 4, &[
            (b"RecentlyPlayedEntity", rp_schema, 0),
            (b"SongEntity", song_schema, 0),
        ]);
        file[ps * 4..ps * 5].copy_from_slice(&info_p);

        // Page 5: SongEntity id=7
        let id7 = ((7i64 as u64) ^ (1u64 << 63)).to_le_bytes();
        let song_obj = encode_isar_song("/storage/music/vamp.flac", "Vamp Anthem", "Playboi Carti");
        let song_p = build_leaf_page(ps, 5, &[(&id7, &song_obj, 0)]);
        file[ps * 5..ps * 6].copy_from_slice(&song_p);

        // Page 6: RecentlyPlayedEntity id=1 played in 2025
        let id1 = ((1i64 as u64) ^ (1u64 << 63)).to_le_bytes();
        let played_ms = 1_740_000_000_000i64;
        let rp_obj = encode_isar_rp(124_000, played_ms * 1000, 7);
        let rp_p = build_leaf_page(ps, 6, &[(&id1, &rp_obj, 0)]);
        file[ps * 6..ps * 7].copy_from_slice(&rp_p);

        let tmp = std::env::temp_dir().join("lokal_test_flick_player.isar");
        fs::write(&tmp, &file).unwrap();

        let mut db = LibraryDb::open(":memory:").unwrap();
        let res = import_flutter_isar_history(&mut db, tmp.to_str().unwrap()).unwrap();
        let _ = fs::remove_file(&tmp);

        assert_eq!(res["history_imported"], 1);
        let hist = db.play_history_list(50, 0).unwrap();
        assert_eq!(hist.len(), 1);
        assert_eq!(hist[0].title, "Vamp Anthem");
        assert_eq!(hist[0].artist, "Playboi Carti");
        assert_eq!(hist[0].played_at, played_ms);
        assert_eq!(hist[0].duration_played_ms, 124_000);
    }

    #[test]
    fn import_flutter_playlists_populates_existing_empty_playlists_from_backup_ids() {
        let mut db = LibraryDb::open(":memory:").unwrap();
        db.upsert_tracks(&[TrackInput {
            id: Some("ms_999".to_string()),
            title: "10%".to_string(),
            artist: "KAYTRANADA, Kali Uchis".to_string(),
            album: "BUBBA".to_string(),
            genre: None,
            duration_ms: 186_000,
            uri: "content://media/external/audio/media/999".to_string(),
            artwork_uri: None,
            codec: Some("flac".to_string()),
            sample_rate_hz: Some(44100),
            bit_depth: Some(16),
            bitrate_kbps: None,
            folder_path: None,
            year: None,
        }])
        .unwrap();

        // Simulate empty playlist already created by v1 migration
        let empty = db.create_playlist("Late Night", "").unwrap();
        assert_eq!(db.playlist_tracks(&empty.id).unwrap().len(), 0);

        let playlists_json = r#"[{"id":"p1","name":"Late Night","songIds":["42"]}]"#;
        let backup_songs = r#"[{"id":42,"title":"10%","artist":"KAYTRANADA","filePath":"/storage/emulated/0/Music/10%.flac"}]"#;

        let res = import_flutter_playlists(&mut db, playlists_json, None, Some(backup_songs)).unwrap();
        assert_eq!(res["tracks_linked"], 1);
        // Must populate existing playlist in-place (still 1 playlist total, now with 1 real ms_999 track!)
        let pls = db.list_playlists().unwrap();
        assert_eq!(pls.len(), 1);
        assert_eq!(pls[0].track_count, 1);
        let tracks = db.playlist_tracks(&empty.id).unwrap();
        assert_eq!(tracks.len(), 1);
        assert_eq!(tracks[0].id, "ms_999");
    }
}
