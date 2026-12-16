use chrono::Utc;
use parking_lot::Mutex;
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use std::collections::HashMap;
use std::net::{SocketAddr, UdpSocket};
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};
use std::thread;
use std::time::Duration;

pub const LOKAL_LINK_UDP_PORT: u16 = 47832;
pub const LOKAL_LINK_DEFAULT_HTTP_PORT: u16 = 47831;
pub const LOKAL_LINK_PROTO: &str = "lokal-link-v2";

/// UDP LAN beacon emitted by Lokal Desktop 1.1.0 on port 47832.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LinkBeacon {
    pub proto: String,
    pub id: String,
    pub name: String,
    pub platform: String,
    pub version: String,
    pub host: String,
    pub port: u16,
    #[serde(default)]
    pub playing: bool,
    #[serde(default)]
    pub title: Option<String>,
    #[serde(default)]
    pub artist: Option<String>,
    #[serde(default)]
    pub position_ms: i64,
    #[serde(default)]
    pub duration_ms: i64,
    #[serde(default)]
    pub pin_required: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DiscoveredDevice {
    pub id: String,
    pub name: String,
    pub platform: String,
    pub version: String,
    pub host: String,
    pub port: u16,
    pub base_url: String,
    pub playing: bool,
    pub title: Option<String>,
    pub artist: Option<String>,
    pub position_ms: i64,
    pub duration_ms: i64,
    pub pin_required: bool,
    pub last_seen_ms: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct HandoffTrack {
    pub id: String,
    pub title: String,
    pub artist: String,
    #[serde(default)]
    pub album: String,
    #[serde(default)]
    pub duration_ms: i64,
    #[serde(default)]
    pub stream_url: Option<String>,
    #[serde(default)]
    pub artwork_url: Option<String>,
    #[serde(default)]
    pub codec: Option<String>,
    #[serde(default)]
    pub sample_rate_hz: Option<u32>,
    #[serde(default)]
    pub bit_depth: Option<u16>,
    #[serde(default)]
    pub bitrate_kbps: Option<u32>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct HandoffPullResponse {
    pub track: Option<HandoffTrack>,
    #[serde(default)]
    pub position_ms: i64,
    #[serde(default)]
    pub stream_url: Option<String>,
    #[serde(default)]
    pub artwork_url: Option<String>,
    #[serde(default)]
    pub queue: Vec<HandoffTrack>,
    #[serde(default)]
    pub playing: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct HandoffPushRequest {
    pub track_id: String,
    pub title: String,
    pub artist: String,
    pub position_ms: i64,
    pub play: bool,
}

pub fn parse_discovery_beacon(raw_json: &str, sender_ip: Option<&str>) -> Option<DiscoveredDevice> {
    let beacon: LinkBeacon = serde_json::from_str(raw_json).ok()?;
    if beacon.proto != LOKAL_LINK_PROTO {
        return None;
    }
    let resolved_host = if beacon.host.trim().is_empty()
        || beacon.host == "0.0.0.0"
        || beacon.host == "127.0.0.1"
    {
        sender_ip.unwrap_or(&beacon.host).to_string()
    } else {
        beacon.host.clone()
    };
    let port = if beacon.port == 0 {
        LOKAL_LINK_DEFAULT_HTTP_PORT
    } else {
        beacon.port
    };
    let base_url = format!("http://{resolved_host}:{port}");
    Some(DiscoveredDevice {
        id: beacon.id,
        name: beacon.name,
        platform: beacon.platform,
        version: beacon.version,
        host: resolved_host,
        port,
        base_url,
        playing: beacon.playing,
        title: beacon.title,
        artist: beacon.artist,
        position_ms: beacon.position_ms,
        duration_ms: beacon.duration_ms,
        pin_required: beacon.pin_required,
        last_seen_ms: Utc::now().timestamp_millis(),
    })
}

pub struct LinkDiscoveryManager {
    devices: Arc<Mutex<HashMap<String, DiscoveredDevice>>>,
    running: Arc<AtomicBool>,
}

impl LinkDiscoveryManager {
    pub fn new() -> Self {
        Self {
            devices: Arc::new(Mutex::new(HashMap::new())),
            running: Arc::new(AtomicBool::new(false)),
        }
    }

    pub fn start(&self) -> Result<bool, String> {
        if self.running.swap(true, Ordering::SeqCst) {
            return Ok(true);
        }

        let socket = UdpSocket::bind(SocketAddr::from(([0, 0, 0, 0], LOKAL_LINK_UDP_PORT)))
            .map_err(|e| {
                self.running.store(false, Ordering::SeqCst);
                format!("failed to bind UDP discovery port {LOKAL_LINK_UDP_PORT}: {e}")
            })?;
        let _ = socket.set_broadcast(true);
        let _ = socket.set_read_timeout(Some(Duration::from_millis(600)));

        let devices = Arc::clone(&self.devices);
        let running = Arc::clone(&self.running);

        thread::Builder::new()
            .name("lokal-link-udp".to_string())
            .spawn(move || {
                let mut buf = [0u8; 8192];
                while running.load(Ordering::Relaxed) {
                    match socket.recv_from(&mut buf) {
                        Ok((len, src)) => {
                            if let Ok(text) = std::str::from_utf8(&buf[..len]) {
                                let sender_ip = src.ip().to_string();
                                if let Some(dev) = parse_discovery_beacon(text, Some(&sender_ip)) {
                                    devices.lock().insert(dev.id.clone(), dev);
                                }
                            }
                        }
                        Err(_) => {
                            // Timeout or transient error; prune stale devices periodically.
                        }
                    }
                    let now = Utc::now().timestamp_millis();
                    devices.lock().retain(|_, d| now - d.last_seen_ms <= 20_000);
                }
            })
            .map_err(|e| {
                self.running.store(false, Ordering::SeqCst);
                format!("failed to spawn discovery thread: {e}")
            })?;

        Ok(true)
    }

    pub fn stop(&self) {
        self.running.store(false, Ordering::SeqCst);
    }

    pub fn is_running(&self) -> bool {
        self.running.load(Ordering::Relaxed)
    }

    pub fn list_devices(&self) -> Vec<DiscoveredDevice> {
        let now = Utc::now().timestamp_millis();
        let mut guard = self.devices.lock();
        guard.retain(|_, d| now - d.last_seen_ms <= 20_000);
        let mut list: Vec<DiscoveredDevice> = guard.values().cloned().collect();
        list.sort_by(|a, b| a.name.cmp(&b.name));
        list
    }
}

pub struct LinkHttpClient {
    agent: ureq::Agent,
}

impl LinkHttpClient {
    pub fn new() -> Self {
        let agent = ureq::AgentBuilder::new()
            .timeout_connect(Duration::from_secs(3))
            .timeout_read(Duration::from_secs(6))
            .user_agent("LokalNative/1.0.0")
            .build();
        Self { agent }
    }

    pub fn normalize_base_url(input: &str) -> String {
        let trimmed = input.trim().trim_end_matches('/');
        if trimmed.starts_with("http://") || trimmed.starts_with("https://") {
            trimmed.to_string()
        } else if trimmed.contains(':') {
            format!("http://{trimmed}")
        } else {
            format!("http://{trimmed}:{LOKAL_LINK_DEFAULT_HTTP_PORT}")
        }
    }

    fn get_json(&self, base_url: &str, path: &str, pin: Option<&str>, query: &[(&str, &str)]) -> Result<Value, String> {
        let url = format!("{}{}", Self::normalize_base_url(base_url), path);
        let mut req = self.agent.get(&url);
        if let Some(p) = pin.filter(|s| !s.trim().is_empty()) {
            req = req.set("X-Lokal-Pin", p.trim()).query("pin", p.trim());
        }
        for (k, v) in query {
            req = req.query(k, v);
        }
        let resp = req.call().map_err(|e| format!("GET {path} failed: {e}"))?;
        resp.into_json::<Value>()
            .map_err(|e| format!("GET {path} invalid JSON: {e}"))
    }

    fn post_json(&self, base_url: &str, path: &str, pin: Option<&str>, body: Value) -> Result<Value, String> {
        let url = format!("{}{}", Self::normalize_base_url(base_url), path);
        let mut req = self.agent.post(&url).set("Content-Type", "application/json");
        if let Some(p) = pin.filter(|s| !s.trim().is_empty()) {
            req = req.set("X-Lokal-Pin", p.trim()).query("pin", p.trim());
        }
        let resp = req
            .send_json(body)
            .map_err(|e| format!("POST {path} failed: {e}"))?;
        resp.into_json::<Value>()
            .map_err(|e| format!("POST {path} invalid JSON: {e}"))
    }

    pub fn get_info(&self, base_url: &str, pin: Option<&str>) -> Result<Value, String> {
        self.get_json(base_url, "/api/info", pin, &[])
    }

    pub fn get_state(&self, base_url: &str, pin: Option<&str>) -> Result<Value, String> {
        self.get_json(base_url, "/api/state", pin, &[])
    }

    pub fn get_devices(&self, base_url: &str, pin: Option<&str>) -> Result<Value, String> {
        self.get_json(base_url, "/api/devices", pin, &[])
    }

    pub fn get_queue(&self, base_url: &str, pin: Option<&str>) -> Result<Value, String> {
        self.get_json(base_url, "/api/queue", pin, &[])
    }

    pub fn get_lyrics(&self, base_url: &str, pin: Option<&str>) -> Result<Value, String> {
        self.get_json(base_url, "/api/lyrics", pin, &[])
    }

    pub fn search_library(&self, base_url: &str, pin: Option<&str>, query: &str) -> Result<Value, String> {
        self.get_json(base_url, "/api/library", pin, &[("q", query)])
    }

    pub fn register_device(
        &self,
        base_url: &str,
        pin: Option<&str>,
        device_id: &str,
        device_name: &str,
        platform: &str,
    ) -> Result<Value, String> {
        self.post_json(
            base_url,
            "/api/devices/register",
            pin,
            json!({
                "id": device_id,
                "name": device_name,
                "platform": platform,
                "version": env!("CARGO_PKG_VERSION"),
            }),
        )
    }

    pub fn send_command(
        &self,
        base_url: &str,
        pin: Option<&str>,
        command: &str,
        args: Option<Value>,
    ) -> Result<Value, String> {
        let mut payload = match args {
            Some(Value::Object(map)) => map,
            _ => serde_json::Map::new(),
        };
        payload.insert("command".to_string(), Value::String(command.to_string()));
        payload.insert("action".to_string(), Value::String(command.to_string()));
        self.post_json(base_url, "/api/command", pin, Value::Object(payload))
    }

    /// Morneye-style Seamless Playback Handoff: pull active playback + queue from Desktop.
    pub fn handoff_pull(
        &self,
        base_url: &str,
        pin: Option<&str>,
    ) -> Result<HandoffPullResponse, String> {
        let raw = self.post_json(base_url, "/api/handoff/pull", pin, json!({}))?;
        parse_handoff_pull_response(&raw, &Self::normalize_base_url(base_url), pin)
    }

    /// Seamless Playback Handoff: push playback from phone cleanly back to Desktop.
    pub fn handoff_push(
        &self,
        base_url: &str,
        pin: Option<&str>,
        req: &HandoffPushRequest,
    ) -> Result<Value, String> {
        let body = serde_json::to_value(req)
            .map_err(|e| format!("failed to serialize handoff push: {e}"))?;
        self.post_json(base_url, "/api/handoff/push", pin, body)
    }
}

pub fn resolve_remote_url(base_url: &str, path_or_url: Option<&str>, pin: Option<&str>) -> Option<String> {
    let raw = path_or_url?.trim();
    if raw.is_empty() {
        return None;
    }
    let mut full = if raw.starts_with("http://") || raw.starts_with("https://") {
        raw.to_string()
    } else if raw.starts_with('/') {
        format!("{}{}", base_url.trim_end_matches('/'), raw)
    } else {
        format!("{}/{}", base_url.trim_end_matches('/'), raw)
    };
    if let Some(p) = pin.filter(|s| !s.trim().is_empty()) {
        if !full.contains("pin=") {
            let sep = if full.contains('?') { '&' } else { '?' };
            full.push(sep);
            full.push_str("pin=");
            full.push_str(p.trim());
        }
    }
    Some(full)
}

pub fn parse_handoff_pull_response(
    raw: &Value,
    base_url: &str,
    pin: Option<&str>,
) -> Result<HandoffPullResponse, String> {
    let mut parsed: HandoffPullResponse = serde_json::from_value(raw.clone())
        .map_err(|e| format!("invalid handoff pull payload: {e}"))?;

    parsed.stream_url = resolve_remote_url(base_url, parsed.stream_url.as_deref(), pin);
    parsed.artwork_url = resolve_remote_url(base_url, parsed.artwork_url.as_deref(), pin);

    if let Some(ref mut track) = parsed.track {
        track.stream_url = resolve_remote_url(base_url, track.stream_url.as_deref(), pin)
            .or_else(|| parsed.stream_url.clone());
        track.artwork_url = resolve_remote_url(base_url, track.artwork_url.as_deref(), pin)
            .or_else(|| parsed.artwork_url.clone());
    }

    for item in &mut parsed.queue {
        item.stream_url = resolve_remote_url(base_url, item.stream_url.as_deref(), pin);
        item.artwork_url = resolve_remote_url(base_url, item.artwork_url.as_deref(), pin);
    }

    Ok(parsed)
}
