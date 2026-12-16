use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

pub const MAX_SESSION_RECENT_IDS: usize = 200;
const DECLUMP_LOOKAHEAD: usize = 14;

static ENTROPY_COUNTER: AtomicU64 = AtomicU64::new(0x9E37_79B9_7F4A_7C15);

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ShuffleCandidate {
    pub id: String,
    #[serde(default)]
    pub artist: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SmartShuffleResult {
    pub ordered_ids: Vec<String>,
    pub cooldown_window: usize,
    pub recent_count: usize,
}

/// Fast, non-zero-seeded SplitMix64 PRNG for continuous weighted sampling.
pub struct SplitMix64 {
    state: u64,
}

impl SplitMix64 {
    pub fn from_entropy() -> Self {
        let nanos = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_nanos() as u64)
            .unwrap_or(0xA5A5_5A5A_1234_5678);
        let counter = ENTROPY_COUNTER.fetch_add(0x9E37_79B9_7F4A_7C15, Ordering::Relaxed);
        let stack_addr = (&nanos as *const u64 as usize) as u64;
        let mixed = nanos ^ counter.rotate_left(17) ^ stack_addr.rotate_right(11);
        Self::from_seed(mixed)
    }

    pub fn from_seed(seed: u64) -> Self {
        let non_zero = if seed == 0 {
            0xD1B5_4A32_D192_ED03
        } else {
            seed
        };
        Self { state: non_zero }
    }

    #[inline]
    pub fn next_u64(&mut self) -> u64 {
        self.state = self.state.wrapping_add(0x9E37_79B9_7F4A_7C15);
        let mut z = self.state;
        z = (z ^ (z >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
        z = (z ^ (z >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
        z ^ (z >> 31)
    }

    /// Returns a uniform f64 strictly inside (1e-12, 1.0) so `-ln(u)` is always finite and > 0.
    #[inline]
    pub fn next_open_unit_f64(&mut self) -> f64 {
        // Use top 53 bits for exact IEEE-754 mantissa uniformity in [0, 1)
        let u = ((self.next_u64() >> 11) as f64) * (1.0 / ((1u64 << 53) as f64));
        u.clamp(1e-12, 1.0 - 1e-12)
    }
}

/// Adaptive cooldown window that scales smoothly with library size `n`.
/// For N = 180, cooldown = 60 tracks, leaving 120 tracks competing freely.
pub fn compute_cooldown_window(track_count: usize, unique_recent_count: usize) -> usize {
    if track_count == 0 || unique_recent_count == 0 {
        return 0;
    }
    let scaled = ((track_count as f64) * 0.35).round() as usize;
    let target = scaled.clamp(1, 60);
    unique_recent_count.min(target)
}

/// Compute continuous sampling weight for a track based on its recency rank.
/// - Recently played (`rank < cooldown`): smooth quadratic penalty `0.04 + 0.36 * (rank/cooldown)^2`
/// - Played earlier (`rank >= cooldown`): neutral `1.0`
/// - Never played (`None`): gentle freshness boost `1.22` (never a hard bucket wall)
#[inline]
pub fn track_weight(rank: Option<usize>, cooldown: usize) -> f64 {
    match rank {
        Some(r) if cooldown > 0 && r < cooldown => {
            let ratio = (r as f64) / (cooldown as f64);
            0.04 + 0.36 * ratio * ratio
        }
        Some(_) => 1.0,
        None => 1.22,
    }
}

/// Continuous Weighted Smart Shuffle (Efraimidis-Spirakis exponential race) + O(N) Artist De-Clumping.
pub fn smart_shuffle(
    tracks: &[ShuffleCandidate],
    recent_ids: &[String],
    pin_track_id: Option<&str>,
) -> SmartShuffleResult {
    let mut rng = SplitMix64::from_entropy();
    smart_shuffle_with_rng(tracks, recent_ids, pin_track_id, &mut rng)
}

pub fn smart_shuffle_with_seed(
    tracks: &[ShuffleCandidate],
    recent_ids: &[String],
    pin_track_id: Option<&str>,
    seed: u64,
) -> SmartShuffleResult {
    let mut rng = SplitMix64::from_seed(seed);
    smart_shuffle_with_rng(tracks, recent_ids, pin_track_id, &mut rng)
}

fn smart_shuffle_with_rng(
    tracks: &[ShuffleCandidate],
    recent_ids: &[String],
    pin_track_id: Option<&str>,
    rng: &mut SplitMix64,
) -> SmartShuffleResult {
    let n = tracks.len();
    if n == 0 {
        return SmartShuffleResult {
            ordered_ids: Vec::new(),
            cooldown_window: 0,
            recent_count: 0,
        };
    }

    // Deduplicate recent_ids keeping the most recent (lowest) rank.
    let mut rank_map: HashMap<&str, usize> = HashMap::with_capacity(recent_ids.len().min(MAX_SESSION_RECENT_IDS));
    for id in recent_ids.iter().take(MAX_SESSION_RECENT_IDS) {
        let next_rank = rank_map.len();
        rank_map.entry(id.as_str()).or_insert(next_rank);
    }

    let unique_recent = rank_map.len();
    let cooldown = compute_cooldown_window(n, unique_recent);

    if n == 1 {
        return SmartShuffleResult {
            ordered_ids: vec![tracks[0].id.clone()],
            cooldown_window: cooldown,
            recent_count: unique_recent,
        };
    }

    // Efraimidis-Spirakis exponential race: sort ascending by k = -ln(U) / w.
    let mut scored: Vec<(usize, f64)> = Vec::with_capacity(n);
    for (idx, t) in tracks.iter().enumerate() {
        let rank = rank_map.get(t.id.as_str()).copied();
        let w = track_weight(rank, cooldown);
        let u = rng.next_open_unit_f64();
        let key = -u.ln() / w;
        scored.push((idx, key));
    }

    scored.sort_by(|a, b| a.1.total_cmp(&b.1));
    let mut order: Vec<usize> = scored.into_iter().map(|(idx, _)| idx).collect();

    // Pin requested track at index 0 before artist de-clumping so index 1 also avoids the pinned artist.
    if let Some(pin_id) = pin_track_id.filter(|s| !s.is_empty()) {
        if let Some(pos) = order.iter().position(|&idx| tracks[idx].id == pin_id) {
            if pos > 0 {
                let pinned = order.remove(pos);
                order.insert(0, pinned);
            }
        }
    }

    // Precompute normalized lowercase artists for O(N) de-clumping pass.
    let norm_artists: Vec<String> = tracks
        .iter()
        .map(|t| t.artist.trim().to_ascii_lowercase())
        .collect();

    // Artist De-Clumping Pass (O(N)): break consecutive identical artists using local lookahead.
    let len = order.len();
    for i in 1..len {
        let prev_artist = &norm_artists[order[i - 1]];
        if prev_artist.is_empty() {
            continue;
        }
        if &norm_artists[order[i]] == prev_artist {
            let end = (i + DECLUMP_LOOKAHEAD).min(len);
            if let Some(swap_j) = ((i + 1)..end).find(|&j| &norm_artists[order[j]] != prev_artist) {
                order.swap(i, swap_j);
            }
        }
    }

    let ordered_ids = order.into_iter().map(|idx| tracks[idx].id.clone()).collect();
    SmartShuffleResult {
        ordered_ids,
        cooldown_window: cooldown,
        recent_count: unique_recent,
    }
}

/// Push a track ID to the front of an in-memory recency list (deduplicated & capped).
pub fn push_session_recent(recent: &mut Vec<String>, track_id: &str) {
    let trimmed = track_id.trim();
    if trimmed.is_empty() {
        return;
    }
    if let Some(pos) = recent.iter().position(|id| id == trimmed) {
        recent.remove(pos);
    }
    recent.insert(0, trimmed.to_string());
    if recent.len() > MAX_SESSION_RECENT_IDS {
        recent.truncate(MAX_SESSION_RECENT_IDS);
    }
}

/// Merge in-memory session recents (including quick <3s skips) ahead of SQLite history.
pub fn merge_recent_ids(
    session_recent: &[String],
    db_recent: &[String],
    extra_recent: &[String],
) -> Vec<String> {
    let mut merged = Vec::with_capacity(MAX_SESSION_RECENT_IDS);
    let mut seen = std::collections::HashSet::with_capacity(MAX_SESSION_RECENT_IDS);
    for id in session_recent
        .iter()
        .chain(extra_recent.iter())
        .chain(db_recent.iter())
    {
        if merged.len() >= MAX_SESSION_RECENT_IDS {
            break;
        }
        if !id.is_empty() && seen.insert(id.as_str()) {
            merged.push(id.clone());
        }
    }
    merged
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::HashSet;

    #[test]
    fn smart_shuffle_180_track_library_avoids_stuck_subset() {
        // 18 artists x 10 tracks = 180-track library (exact scenario where fixed bucket walls got stuck)
        let mut library = Vec::with_capacity(180);
        for artist_idx in 0..18 {
            for track_idx in 0..10 {
                library.push(ShuffleCandidate {
                    id: format!("a{artist_idx:02}_t{track_idx:02}"),
                    artist: format!("Artist {artist_idx:02}"),
                });
            }
        }
        let artist_lookup: HashMap<String, String> = library
            .iter()
            .map(|c| (c.id.clone(), c.artist.clone()))
            .collect();

        let mut recent_ids: Vec<String> = Vec::new();
        let mut unique_seen: HashSet<String> = HashSet::new();
        let mut immediate_repeats = 0usize;
        let mut consecutive_same_artist = 0usize;
        let mut total_transitions = 0usize;
        let mut last_played_id: Option<String> = None;

        // Simulate 40 reshuffled listening sessions of 15 plays each (600 plays total)
        for session in 0..40u64 {
            let res = smart_shuffle_with_seed(&library, &recent_ids, None, 0x51A7_0001 + session * 97);
            assert_eq!(res.ordered_ids.len(), 180);

            let session_slice = &res.ordered_ids[..15];
            for (idx, id) in session_slice.iter().enumerate() {
                unique_seen.insert(id.clone());

                if let Some(ref prev) = last_played_id {
                    if prev == id {
                        immediate_repeats += 1;
                    }
                }
                if idx > 0 {
                    total_transitions += 1;
                    if artist_lookup[&session_slice[idx - 1]] == artist_lookup[id] {
                        consecutive_same_artist += 1;
                    }
                }

                // Every visited track (even quick skips) enters recency immediately.
                push_session_recent(&mut recent_ids, id);
                last_played_id = Some(id.clone());
            }
        }

        // Over 40 sessions of 15 plays, nearly the entire 180-track library must surface (> 155/180).
        assert!(
            unique_seen.len() > 155,
            "Expected > 155/180 unique tracks to surface, got {}",
            unique_seen.len()
        );
        // Immediate back-to-back repeats across sessions should be practically zero.
        assert!(
            immediate_repeats <= 2,
            "Too many immediate repeats across sessions: {immediate_repeats}"
        );
        // Artist de-clumping should eliminate almost all consecutive same-artist pairs.
        let clump_rate = (consecutive_same_artist as f64) / (total_transitions as f64);
        assert!(
            clump_rate < 0.03,
            "Artist clump rate too high: {:.2}% ({consecutive_same_artist}/{total_transitions})",
            clump_rate * 100.0
        );
    }

    #[test]
    fn smart_shuffle_pins_current_track_and_declumps_following_artist() {
        let library = vec![
            ShuffleCandidate { id: "t1".into(), artist: "Kiasmos".into() },
            ShuffleCandidate { id: "t2".into(), artist: "Kiasmos".into() },
            ShuffleCandidate { id: "t3".into(), artist: "Nils Frahm".into() },
            ShuffleCandidate { id: "t4".into(), artist: "Bonobo".into() },
            ShuffleCandidate { id: "t5".into(), artist: "Four Tet".into() },
        ];
        let res = smart_shuffle_with_seed(&library, &[], Some("t1"), 42);
        assert_eq!(res.ordered_ids[0], "t1");
        assert_eq!(res.ordered_ids.len(), 5);
        assert_ne!(res.ordered_ids[1], "t2", "Next track after pinned track should not share the same artist");
    }
}
