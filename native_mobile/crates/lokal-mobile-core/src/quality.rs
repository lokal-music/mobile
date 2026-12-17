use serde::{Deserialize, Serialize};

/// Honest audio source quality classification.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum AudioQualityTier {
    HiResLossless,
    Lossless,
    High,
    Standard,
}

impl AudioQualityTier {
    pub fn label(self) -> &'static str {
        match self {
            Self::HiResLossless => "Hi-Res Lossless",
            Self::Lossless => "Lossless",
            Self::High => "High",
            Self::Standard => "Standard",
        }
    }
}

/// Classify a track's audio quality tier honestly from format metadata.
pub fn classify_quality(
    codec: &str,
    sample_rate_hz: Option<u32>,
    bit_depth: Option<u16>,
    bitrate_kbps: Option<u32>,
) -> AudioQualityTier {
    let lower = codec.trim().to_ascii_lowercase();
    let is_lossless = matches!(
        lower.as_str(),
        "flac" | "alac" | "wav" | "aiff" | "pcm" | "dsd" | "dsf" | "dff" | "wavpack" | "wv" | "ape"
    ) || lower.contains("flac")
        || lower.contains("alac")
        || lower.contains("pcm")
        || lower.contains("wav")
        || lower.contains("dsd");

    if is_lossless {
        let sr = sample_rate_hz.unwrap_or(44_100);
        let bd = bit_depth.unwrap_or(16);
        if sr > 48_000 || bd > 16 || lower.contains("dsd") || lower == "dsf" || lower == "dff" {
            AudioQualityTier::HiResLossless
        } else {
            AudioQualityTier::Lossless
        }
    } else if bitrate_kbps.unwrap_or(0) >= 256 {
        AudioQualityTier::High
    } else {
        AudioQualityTier::Standard
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SignalPathInput {
    pub platform: String,
    pub engine: String,
    pub codec: String,
    pub sample_rate_hz: Option<u32>,
    pub bit_depth: Option<u16>,
    pub bitrate_kbps: Option<u32>,
    /// True whenever audio passes through Android AudioFlinger / iOS CoreAudio OS mixer.
    pub os_mixed: bool,
    /// True if an exclusive hardware transport (e.g. verified USB UAC2) is active.
    pub exclusive_hardware_transport: bool,
    /// True if EQ or any other DSP processing is enabled.
    pub eq_enabled: bool,
    pub dsp_enabled: bool,
    /// Current playback speed multiplier (1.0 = unmodified).
    pub playback_speed: f32,
    /// Optional human-readable output device name (e.g. "Phone Speaker", "Bluetooth AAC").
    pub output_route: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SignalPathStage {
    pub title: String,
    pub detail: String,
    pub alters_signal: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SignalPathVerdict {
    pub quality_tier: AudioQualityTier,
    pub quality_label: String,
    /// Strictly true ONLY for verified lossless + exclusive hardware transport + zero OS mixing + zero DSP.
    /// NEVER true for OS-mixed Android Media3 / iOS AVFoundation playback or when EQ/DSP/speed is active.
    pub is_bit_perfect: bool,
    pub verdict_title: String,
    pub verdict_detail: String,
    pub stages: Vec<SignalPathStage>,
    pub warnings: Vec<String>,
}

pub fn evaluate_signal_path(input: &SignalPathInput) -> SignalPathVerdict {
    let tier = classify_quality(
        &input.codec,
        input.sample_rate_hz,
        input.bit_depth,
        input.bitrate_kbps,
    );
    let is_lossless = matches!(
        tier,
        AudioQualityTier::HiResLossless | AudioQualityTier::Lossless
    );
    let speed_modified = (input.playback_speed - 1.0).abs() > 0.005;
    let any_dsp = input.eq_enabled || input.dsp_enabled || speed_modified;

    // Honesty invariant: OS-mixed, DSP-processed, speed-altered, lossy, or non-exclusive
    // paths can NEVER be described as bit-perfect.
    let is_bit_perfect =
        is_lossless && !input.os_mixed && input.exclusive_hardware_transport && !any_dsp;

    let mut stages = Vec::new();
    let mut warnings = Vec::new();

    let source_spec = match (input.sample_rate_hz, input.bit_depth, input.bitrate_kbps) {
        (Some(sr), Some(bd), _) => format!("{} • {:.1} kHz / {}-bit", input.codec.to_uppercase(), sr as f64 / 1000.0, bd),
        (Some(sr), None, Some(br)) => format!("{} • {:.1} kHz • {} kbps", input.codec.to_uppercase(), sr as f64 / 1000.0, br),
        (_, _, Some(br)) => format!("{} • {} kbps", input.codec.to_uppercase(), br),
        _ => input.codec.to_uppercase(),
    };
    stages.push(SignalPathStage {
        title: "Source".to_string(),
        detail: format!("{} ({})", source_spec, tier.label()),
        alters_signal: !is_lossless,
    });

    stages.push(SignalPathStage {
        title: "Decode Engine".to_string(),
        detail: format!("{} on {}", input.engine, input.platform),
        alters_signal: false,
    });

    if input.eq_enabled {
        stages.push(SignalPathStage {
            title: "10-Band Equalizer DSP".to_string(),
            detail: "Active tone shaping modifies PCM samples".to_string(),
            alters_signal: true,
        });
        warnings.push("Equalizer DSP is active; output is processed, not bit-perfect.".to_string());
    }

    if input.dsp_enabled && !input.eq_enabled {
        stages.push(SignalPathStage {
            title: "Audio DSP".to_string(),
            detail: "Signal processing active".to_string(),
            alters_signal: true,
        });
        warnings.push("Audio DSP is active; output is not bit-perfect.".to_string());
    }

    if speed_modified {
        stages.push(SignalPathStage {
            title: "Time-Stretch / Speed".to_string(),
            detail: format!("{:.2}x playback speed resamples audio", input.playback_speed),
            alters_signal: true,
        });
        warnings.push(format!(
            "Playback speed is {:.2}x; audio is time-stretched and not bit-perfect.",
            input.playback_speed
        ));
    }

    if input.os_mixed || !input.exclusive_hardware_transport {
        let mixer_label = match input.platform.to_ascii_lowercase().as_str() {
            "android" => "Android OS Mixer (AudioFlinger / Resampler)",
            "ios" => "iOS CoreAudio Mixer (AVAudioSession)",
            _ => "OS System Audio Mixer",
        };
        stages.push(SignalPathStage {
            title: "Output Transport".to_string(),
            detail: match &input.output_route {
                Some(route) if !route.is_empty() => format!("{mixer_label} → {route}"),
                _ => mixer_label.to_string(),
            },
            alters_signal: true,
        });
        warnings.push(
            "Audio is routed through the operating system mixer (not exclusive bit-perfect hardware passthrough)."
                .to_string(),
        );
    } else {
        stages.push(SignalPathStage {
            title: "Output Transport".to_string(),
            detail: input
                .output_route
                .clone()
                .unwrap_or_else(|| "Verified Exclusive Hardware Output".to_string()),
            alters_signal: false,
        });
    }

    let (verdict_title, verdict_detail) = if is_bit_perfect {
        (
            "Direct Exclusive Path".to_string(),
            "Lossless source routed to exclusive hardware transport with no OS mixing or DSP."
                .to_string(),
        )
    } else if any_dsp {
        (
            "DSP Processed (Non-Bit-Perfect)".to_string(),
            "Signal is modified by active EQ/DSP or speed adjustment and OS mixing.".to_string(),
        )
    } else if input.os_mixed || !input.exclusive_hardware_transport {
        (
            "OS Mixed (Non-Bit-Perfect)".to_string(),
            "Native OS playback via system mixer; sample rate and gain are managed by the OS."
                .to_string(),
        )
    } else {
        (
            "Lossy Source (Non-Bit-Perfect)".to_string(),
            "Compressed source format decoded to PCM.".to_string(),
        )
    };

    SignalPathVerdict {
        quality_tier: tier,
        quality_label: tier.label().to_string(),
        is_bit_perfect,
        verdict_title,
        verdict_detail,
        stages,
        warnings,
    }
}
