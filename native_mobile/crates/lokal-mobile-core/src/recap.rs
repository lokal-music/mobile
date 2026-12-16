use chrono::{DateTime, Timelike};
use serde::{Deserialize, Serialize};
use std::collections::HashMap;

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
pub struct RecapStats {
    pub total_plays: u64,
    pub total_listening_minutes: f64,
    pub unique_artists: usize,
    pub unique_tracks: usize,
    pub top_artists: Vec<TopArtistStat>,
    pub top_tracks: Vec<TopTrackStat>,
    /// 24-hour listening distribution (index 0..23 = UTC hour of day).
    pub hourly_clock: Vec<u32>,
}

pub fn compute_recap(db: &LibraryDb, top_limit: usize) -> Result<RecapStats, String> {
    let mut stmt = db
        .connection()
        .prepare(
            "
            SELECT track_id, title, artist, duration_played_ms, played_at
            FROM play_history
            ORDER BY played_at DESC
            ",
        )
        .map_err(|e| format!("recap query prepare: {e}"))?;

    let rows = stmt
        .query_map([], |row| {
            Ok((
                row.get::<_, String>(0)?,
                row.get::<_, String>(1)?,
                row.get::<_, String>(2)?,
                row.get::<_, i64>(3)?,
                row.get::<_, i64>(4)?,
            ))
        })
        .map_err(|e| format!("recap query map: {e}"))?;

    let mut total_plays = 0u64;
    let mut total_ms = 0i64;
    let mut hourly_clock = vec![0u32; 24];
    let mut artists: HashMap<String, (u64, i64)> = HashMap::new();
    let mut tracks: HashMap<String, (String, String, u64, i64)> = HashMap::new();

    for row in rows {
        let (track_id, title, artist, duration_ms, played_at_ms) =
            row.map_err(|e| format!("recap row error: {e}"))?;
        total_plays += 1;
        let dur = duration_ms.max(0);
        total_ms += dur;

        if let Some(dt) = DateTime::from_timestamp_millis(played_at_ms) {
            let hour = dt.hour() as usize;
            if hour < 24 {
                hourly_clock[hour] += 1;
            }
        }

        let artist_entry = artists.entry(artist.clone()).or_insert((0, 0));
        artist_entry.0 += 1;
        artist_entry.1 += dur;

        let track_entry = tracks
            .entry(track_id)
            .or_insert_with(|| (title, artist, 0, 0));
        track_entry.2 += 1;
        track_entry.3 += dur;
    }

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
    top_artists.truncate(top_limit.max(1));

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
    top_tracks.truncate(top_limit.max(1));

    Ok(RecapStats {
        total_plays,
        total_listening_minutes: (total_ms as f64) / 60_000.0,
        unique_artists: artists.len(),
        unique_tracks: tracks.len(),
        top_artists,
        top_tracks,
        hourly_clock,
    })
}
