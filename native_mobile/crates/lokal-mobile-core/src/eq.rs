use serde::{Deserialize, Serialize};

pub const EQ_BAND_FREQUENCIES_HZ: [u32; 10] = [
    32, 64, 125, 250, 500, 1_000, 2_000, 4_000, 8_000, 16_000,
];

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct EqBandDefinition {
    pub index: usize,
    pub frequency_hz: u32,
    pub label: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct EqPreset {
    pub id: String,
    pub name: String,
    pub description: String,
    /// Gains in dB (-12.0..=+12.0) corresponding to EQ_BAND_FREQUENCIES_HZ.
    pub gains_db: Vec<f32>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct EqCatalog {
    pub bands: Vec<EqBandDefinition>,
    pub presets: Vec<EqPreset>,
}

pub fn eq_bands() -> Vec<EqBandDefinition> {
    EQ_BAND_FREQUENCIES_HZ
        .iter()
        .enumerate()
        .map(|(index, &hz)| {
            let label = if hz >= 1_000 {
                format!("{}k", hz / 1_000)
            } else {
                format!("{hz}")
            };
            EqBandDefinition {
                index,
                frequency_hz: hz,
                label,
            }
        })
        .collect()
}

pub fn eq_presets() -> Vec<EqPreset> {
    vec![
        EqPreset {
            id: "flat".to_string(),
            name: "Flat".to_string(),
            description: "Neutral 0 dB reference curve".to_string(),
            gains_db: vec![0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0],
        },
        EqPreset {
            id: "bass_boost".to_string(),
            name: "Bass Boost".to_string(),
            description: "Deep sub-bass lift with clean midrange".to_string(),
            gains_db: vec![5.5, 4.5, 3.0, 1.5, 0.0, 0.0, 0.5, 1.0, 1.0, 0.5],
        },
        EqPreset {
            id: "vocal".to_string(),
            name: "Vocal".to_string(),
            description: "Forward clarity in the 1 kHz–4 kHz presence range".to_string(),
            gains_db: vec![-1.5, -1.0, 0.0, 1.5, 3.0, 3.5, 3.0, 2.0, 0.5, 0.0],
        },
        EqPreset {
            id: "acoustic".to_string(),
            name: "Acoustic".to_string(),
            description: "Natural body and crisp string harmonics".to_string(),
            gains_db: vec![2.0, 1.5, 1.0, 0.5, 1.0, 1.5, 2.0, 2.5, 2.0, 1.5],
        },
        EqPreset {
            id: "electronic".to_string(),
            name: "Electronic".to_string(),
            description: "Punchy V-shaped low end and airy synth sparkle".to_string(),
            gains_db: vec![4.5, 3.5, 1.5, -0.5, -1.0, 0.5, 2.0, 3.0, 3.5, 3.0],
        },
        EqPreset {
            id: "studio_warm".to_string(),
            name: "Studio Warm".to_string(),
            description: "Smooth analog warmth with gently tamed treble".to_string(),
            gains_db: vec![2.0, 2.5, 2.0, 1.5, 0.5, 0.0, -0.5, -1.0, -1.5, -2.0],
        },
        EqPreset {
            id: "late_night".to_string(),
            name: "Late Night".to_string(),
            description: "Balanced low-volume listening without harsh peaks".to_string(),
            gains_db: vec![3.0, 2.0, 0.5, -0.5, 0.0, 0.5, 0.5, -0.5, -1.5, -2.5],
        },
    ]
}

pub fn eq_catalog() -> EqCatalog {
    EqCatalog {
        bands: eq_bands(),
        presets: eq_presets(),
    }
}
