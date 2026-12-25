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

    let mut tracks_to_upsert: Vec<TrackInput> = Vec::new();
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
                    let tid = if !song.file_path.is_empty() {
                        song.file_path.clone()
                    } else {
                        format!("flutter_song:{sid}")
                    };
                    existing_by_uri.insert(tid.clone(), tid.clone());
                    tracks_to_upsert.push(TrackInput {
                        id: Some(tid.clone()),
                        title: song.title.clone(),
                        artist: song.artist.clone(),
                        album: song.album.clone(),
                        genre: Some(song.genre.clone()),
                        duration_ms: song.duration_ms,
                        uri: if !song.file_path.is_empty() { song.file_path.clone() } else { tid.clone() },
                        artwork_uri: song.artwork_uri.clone(),
                        codec: Some(song.codec.clone()),
                        sample_rate_hz: None,
                        bit_depth: None,
                        bitrate_kbps: None,
                        folder_path: None,
                        year: Some(song.year),
                    });
                    tid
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
            let album = tj.get("album").and_then(|x| x.as_str()).unwrap_or("").trim().to_string();
            let art = tj.get("artwork_url").and_then(|x| x.as_str()).filter(|s| !s.is_empty()).map(|s| s.to_string());
            let dur_ms = (tj.get("duration").and_then(|x| x.as_f64()).unwrap_or(0.0) * 1000.0) as i64;
            let tkey = o_track_key.and_then(|o| obj.read_string(o)).unwrap_or_else(|| format!("{artist}|{title}"));

            let resolved_id = existing_by_meta
                .get(&(artist.to_ascii_lowercase(), title.to_ascii_lowercase()))
                .cloned()
                .unwrap_or_else(|| {
                    let tid = format!("flutter_event:{tkey}");
                    if !existing_by_uri.contains_key(&tid) {
                        existing_by_uri.insert(tid.clone(), tid.clone());
                        tracks_to_upsert.push(TrackInput {
                            id: Some(tid.clone()),
                            title: title.to_string(),
                            artist: if artist.is_empty() { "Unknown Artist".to_string() } else { artist.to_string() },
                            album,
                            genre: None,
                            duration_ms: dur_ms,
                            uri: tid.clone(),
                            artwork_uri: art,
                            codec: Some("stream".to_string()),
                            sample_rate_hz: None,
                            bit_depth: None,
                            bitrate_kbps: None,
                            folder_path: None,
                            year: None,
                        });
                    }
                    tid
                });

            history_entries.push(PlayHistoryImportEntry {
                track_id: resolved_id,
                title: title.to_string(),
                artist: if artist.is_empty() { "Unknown Artist".to_string() } else { artist.to_string() },
                duration_played_ms: listened_ms,
                played_at_ms: played_ms,
            });
        });
    }

    if !tracks_to_upsert.is_empty() {
        let _ = db.upsert_tracks(&tracks_to_upsert);
    }
    let imported = db.import_play_history_batch(&history_entries)?;

    Ok(serde_json::json!({
        "found": true,
        "songs_read": songs_by_id.len(),
        "history_candidates": history_entries.len(),
        "history_imported": imported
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
}
