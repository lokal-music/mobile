use chrono::{DateTime, NaiveDate, Timelike, Utc};
use serde::{Deserialize, Serialize};
use std::collections::{BTreeSet, HashMap};

use crate::db::LibraryDb;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TopArtistStat {
    pub artist: String,
    pub play_count: u64,
    pub listening_minutes: f64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TopTrackStat {
    pub track_id: String,
    pub title: String,
    pub artist: String,
    pub play_count: u64,
    pub listening_minutes: f64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TopAlbumStat {
    pub album: String,
    pub artist: String,
    pub play_count: u64,
    pub listening_minutes: f64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RecapStats {
    pub total_plays: u64,
    pub total_listening_minutes: f64,
    pub unique_artists: usize,
    pub unique_tracks: usize,
    pub top_artists: Vec<TopArtistStat>,
    pub top_tracks: Vec<TopTrackStat>,
    #[serde(default)]
    pub top_albums: Vec<TopAlbumStat>,
    #[serde(default)]
    pub peak_hour: Option<u32>,
    /// 24-hour listening distribution (index 0..23 = UTC hour of day).
    pub hourly_clock: Vec<u32>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RecapSummary {
    pub week: RecapStats,
    pub month: RecapStats,
    pub year: RecapStats,
    pub all_time: RecapStats,
    pub day_streak: u32,
}

struct PlayRow {
    track_id: String,
    title: String,
    artist: String,
    album: String,
    duration_ms: i64,
    played_at_ms: i64,
}

fn build_recap(rows: &[&PlayRow], top_limit: usize) -> RecapStats {
    let mut total_plays = 0u64;
    let mut total_ms = 0i64;
    let mut hourly_clock = vec![0u32; 24];
    let mut artists: HashMap<String, (u64, i64)> = HashMap::new();
    let mut tracks: HashMap<String, (String, String, u64, i64)> = HashMap::new();
    let mut albums: HashMap<String, (String, String, u64, i64)> = HashMap::new();

    for row in rows {
        total_plays += 1;
        let dur = row.duration_ms.max(0);
        total_ms += dur;

        if let Some(dt) = DateTime::from_timestamp_millis(row.played_at_ms) {
            let hour = dt.hour() as usize;
            if hour < 24 {
                hourly_clock[hour] += 1;
            }
        }

        let artist_entry = artists.entry(row.artist.clone()).or_insert((0, 0));
        artist_entry.0 += 1;
        artist_entry.1 += dur;

        let track_entry = tracks
            .entry(row.track_id.clone())
            .or_insert_with(|| (row.title.clone(), row.artist.clone(), 0, 0));
        track_entry.2 += 1;
        track_entry.3 += dur;

        let album_name = row.album.trim();
        if !album_name.is_empty() && !album_name.eq_ignore_ascii_case("Unknown Album") {
            let key = format!("{}||{}", album_name.to_lowercase(), row.artist.to_lowercase());
            let entry = albums
                .entry(key)
                .or_insert_with(|| (album_name.to_string(), row.artist.clone(), 0, 0));
            entry.2 += 1;
            entry.3 += dur;
        }
    }

    let limit = top_limit.max(1);

    let mut top_artists: Vec<TopArtistStat> = artists
        .iter()
        .map(|(artist, (plays, ms))| TopArtistStat {
            artist: artist.clone(),
            play_count: *plays,
            listening_minutes: (*ms as f64) / 60_000.0,
        })
        .collect();
    top_artists.sort_by(|a, b| {
        b.play_count
            .cmp(&a.play_count)
            .then_with(|| b.listening_minutes.total_cmp(&a.listening_minutes))
            .then_with(|| a.artist.cmp(&b.artist))
    });
    top_artists.truncate(limit);

    let mut top_tracks: Vec<TopTrackStat> = tracks
        .iter()
        .map(|(track_id, (title, artist, plays, ms))| TopTrackStat {
            track_id: track_id.clone(),
            title: title.clone(),
            artist: artist.clone(),
            play_count: *plays,
            listening_minutes: (*ms as f64) / 60_000.0,
        })
        .collect();
    top_tracks.sort_by(|a, b| {
        b.play_count
            .cmp(&a.play_count)
            .then_with(|| b.listening_minutes.total_cmp(&a.listening_minutes))
            .then_with(|| a.title.cmp(&b.title))
    });
    top_tracks.truncate(limit);

    let mut top_albums: Vec<TopAlbumStat> = albums
        .into_values()
        .map(|(album, artist, plays, ms)| TopAlbumStat {
            album,
            artist,
            play_count: plays,
            listening_minutes: (ms as f64) / 60_000.0,
        })
        .collect();
    top_albums.sort_by(|a, b| {
        b.play_count
            .cmp(&a.play_count)
            .then_with(|| b.listening_minutes.total_cmp(&a.listening_minutes))
            .then_with(|| a.album.cmp(&b.album))
    });
    top_albums.truncate(limit);

    let peak_hour = if total_plays == 0 {
        None
    } else {
        hourly_clock
            .iter()
            .enumerate()
            .filter(|(_, count)| **count > 0)
            .max_by_key(|(hour, count)| (**count, std::cmp::Reverse(*hour)))
            .map(|(hour, _)| hour as u32)
    };

    RecapStats {
        total_plays,
        total_listening_minutes: (total_ms as f64) / 60_000.0,
        unique_artists: artists.len(),
        unique_tracks: tracks.len(),
        top_artists,
        top_tracks,
        top_albums,
        peak_hour,
        hourly_clock,
    }
}

fn load_play_rows(db: &LibraryDb) -> Result<Vec<PlayRow>, String> {
    let mut stmt = db
        .connection()
        .prepare(
            "
            SELECT h.track_id, h.title, h.artist, COALESCE(t.album, ''), h.duration_played_ms, h.played_at
            FROM play_history h
            LEFT JOIN tracks t ON t.id = h.track_id
            ORDER BY h.played_at DESC
            ",
        )
        .map_err(|e| format!("recap query prepare: {e}"))?;

    let rows = stmt
        .query_map([], |row| {
            Ok(PlayRow {
                track_id: row.get(0)?,
                title: row.get(1)?,
                artist: row.get(2)?,
                album: row.get(3)?,
                duration_ms: row.get(4)?,
                played_at_ms: row.get(5)?,
            })
        })
        .map_err(|e| format!("recap query map: {e}"))?;

    rows.collect::<Result<Vec<_>, _>>()
        .map_err(|e| format!("recap row error: {e}"))
}

fn compute_day_streak(rows: &[PlayRow], now_ms: i64) -> u32 {
    let mut days: BTreeSet<NaiveDate> = BTreeSet::new();
    for r in rows {
        if let Some(dt) = DateTime::from_timestamp_millis(r.played_at_ms) {
            days.insert(dt.date_naive());
        }
    }
    let Some(today) = DateTime::from_timestamp_millis(now_ms).map(|dt| dt.date_naive()) else {
        return 0;
    };
    let mut cursor = if days.contains(&today) {
        today
    } else if let Some(yesterday) = today.pred_opt() && days.contains(&yesterday) {
        yesterday
    } else {
        return 0;
    };
    let mut streak = 0u32;
    while days.contains(&cursor) {
        streak += 1;
        match cursor.pred_opt() {
            Some(prev) => cursor = prev,
            None => break,
        }
    }
    streak
}

pub fn compute_recap(db: &LibraryDb, top_limit: usize) -> Result<RecapStats, String> {
    let rows = load_play_rows(db)?;
    let refs: Vec<&PlayRow> = rows.iter().collect();
    Ok(build_recap(&refs, top_limit))
}

pub fn compute_recap_summary(db: &LibraryDb, top_limit: usize) -> Result<RecapSummary, String> {
    let now_ms = Utc::now().timestamp_millis();
    compute_recap_summary_at(db, top_limit, now_ms)
}

fn compute_recap_summary_at(
    db: &LibraryDb,
    top_limit: usize,
    now_ms: i64,
) -> Result<RecapSummary, String> {
    let rows = load_play_rows(db)?;
    let day_ms = 86_400_000i64;
    let week_cutoff = now_ms - 7 * day_ms;
    let month_cutoff = now_ms - 30 * day_ms;
    let year_cutoff = now_ms - 365 * day_ms;

    let all_refs: Vec<&PlayRow> = rows.iter().collect();
    let week_refs: Vec<&PlayRow> = rows.iter().filter(|r| r.played_at_ms >= week_cutoff).collect();
    let month_refs: Vec<&PlayRow> = rows.iter().filter(|r| r.played_at_ms >= month_cutoff).collect();
    let year_refs: Vec<&PlayRow> = rows.iter().filter(|r| r.played_at_ms >= year_cutoff).collect();

    Ok(RecapSummary {
        week: build_recap(&week_refs, top_limit),
        month: build_recap(&month_refs, top_limit),
        year: build_recap(&year_refs, top_limit),
        all_time: build_recap(&all_refs, top_limit),
        day_streak: compute_day_streak(&rows, now_ms),
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::db::TrackInput;

    #[test]
    fn recap_summary_buckets_periods_albums_and_streak() {
        let mut db = LibraryDb::open(":memory:").unwrap();
        db.upsert_tracks(&[
            TrackInput {
                id: Some("t1".into()),
                title: "Song A".into(),
                artist: "Artist A".into(),
                album: "Album Alpha".into(),
                genre: Some("Electronic".into()),
                duration_ms: 180_000,
                uri: "file:///a.flac".into(),
                artwork_uri: None,
                codec: Some("flac".into()),
                sample_rate_hz: Some(44100),
                bit_depth: Some(16),
                bitrate_kbps: None,
                folder_path: Some("Music/Electronic".into()),
                year: Some(2024),
            },
            TrackInput {
                id: Some("t2".into()),
                title: "Song B".into(),
                artist: "Artist B".into(),
                album: "Album Beta".into(),
                genre: None,
                duration_ms: 240_000,
                uri: "file:///b.flac".into(),
                artwork_uri: None,
                codec: Some("flac".into()),
                sample_rate_hz: Some(44100),
                bit_depth: Some(16),
                bitrate_kbps: None,
                folder_path: Some("Music/Ambient".into()),
                year: Some(2023),
            },
        ])
        .unwrap();

        let now = 1_760_000_000_000i64;
        let day = 86_400_000i64;
        db.record_play("t1", None, None, 180_000, Some(now - 1000)).unwrap();
        db.record_play("t1", None, None, 180_000, Some(now - day)).unwrap();
        db.record_play("t2", None, None, 240_000, Some(now - 2 * day)).unwrap();
        db.record_play("t2", None, None, 240_000, Some(now - 20 * day)).unwrap();
        db.record_play("t2", None, None, 240_000, Some(now - 120 * day)).unwrap();

        let summary = compute_recap_summary_at(&db, 5, now).unwrap();
        assert_eq!(summary.week.total_plays, 3);
        assert_eq!(summary.month.total_plays, 4);
        assert_eq!(summary.year.total_plays, 5);
        assert_eq!(summary.all_time.total_plays, 5);
        assert_eq!(summary.day_streak, 3);
        assert_eq!(summary.week.top_albums[0].album, "Album Alpha");
        assert!(summary.week.peak_hour.is_some());
        assert_eq!(summary.all_time.top_albums[0].album, "Album Beta");
    }
}
