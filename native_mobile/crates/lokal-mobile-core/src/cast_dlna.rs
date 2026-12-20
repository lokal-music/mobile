use parking_lot::Mutex;
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use std::collections::{HashMap, HashSet};
use std::io::{BufRead, BufReader, Read, Seek, SeekFrom, Write};
use std::net::{IpAddr, Ipv4Addr, TcpListener, TcpStream, UdpSocket};
use std::sync::OnceLock;
use std::time::{Duration, Instant};
use uuid::Uuid;

use crate::accounts::percent_encode;

const SSDP_ADDR: &str = "239.255.255.250";
const SSDP_PORT: u16 = 1900;
const ST_MEDIA_RENDERER: &str = "urn:schemas-upnp-org:device:MediaRenderer:1";
const ST_ZONE_PLAYER: &str = "urn:schemas-upnp-org:device:ZonePlayer:1";
const AV_TRANSPORT_TYPE: &str = "urn:schemas-upnp-org:service:AVTransport:1";
const RENDERING_CONTROL_TYPE: &str = "urn:schemas-upnp-org:service:RenderingControl:1";
const GROUP_RENDERING_CONTROL_TYPE: &str = "urn:schemas-upnp-org:service:GroupRenderingControl:1";
const ZONE_GROUP_TOPOLOGY_TYPE: &str = "urn:schemas-upnp-org:service:ZoneGroupTopology:1";

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct CastDevice {
    pub id: String,
    pub name: String,
    pub backend: String,
    pub is_sonos: bool,
    pub location_url: Option<String>,
    pub control_url: Option<String>,
    pub rendering_control_url: Option<String>,
    pub topology_control_url: Option<String>,
    pub group_rendering_control_url: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DlnaPositionInfo {
    pub position_ms: i64,
    pub duration_ms: i64,
    pub playing: bool,
    pub transport_state: String,
}

fn http_agent(timeout_secs: u64) -> ureq::Agent {
    ureq::AgentBuilder::new()
        .timeout_connect(Duration::from_secs(timeout_secs.min(4)))
        .timeout_read(Duration::from_secs(timeout_secs))
        .timeout_write(Duration::from_secs(timeout_secs.min(5)))
        .build()
}

// --- XML helpers ---

fn xml_escape(s: &str) -> String {
    s.replace('&', "&amp;")
        .replace('<', "&lt;")
        .replace('>', "&gt;")
        .replace('"', "&quot;")
        .replace('\'', "&apos;")
}

fn xml_unescape(s: &str) -> String {
    s.replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
}

/// Extracts the inner text of the first matching XML tag (namespace-prefix insensitive).
pub fn extract_xml_tag(xml: &str, tag: &str) -> Option<String> {
    let lower = xml.to_ascii_lowercase();
    let tag_lower = tag.to_ascii_lowercase();
    let mut pos = 0;
    while let Some(rel) = lower[pos..].find('<') {
        let start = pos + rel;
        if lower[start..].starts_with("</") || lower[start..].starts_with("<?") || lower[start..].starts_with("<!--") {
            pos = start + 1;
            continue;
        }
        let after_lt = start + 1;
        let name_end = lower[after_lt..]
            .find(|c: char| c.is_whitespace() || c == '>' || c == '/')
            .map(|i| after_lt + i)?;
        let full_name = &lower[after_lt..name_end];
        let local = full_name.rsplit(':').next().unwrap_or(full_name);
        if local == tag_lower {
            let gt = lower[name_end..].find('>').map(|i| name_end + i)?;
            if xml.as_bytes()[gt.saturating_sub(1)] == b'/' {
                return Some(String::new());
            }
            let content_start = gt + 1;
            // Find matching closing tag
            let close_pat = format!("</");
            let mut search = content_start;
            while let Some(crel) = lower[search..].find(&close_pat) {
                let cpos = search + crel;
                let cname_start = cpos + 2;
                let cname_end = lower[cname_start..]
                    .find(|c: char| c.is_whitespace() || c == '>')
                    .map(|i| cname_start + i)?;
                let cfull = &lower[cname_start..cname_end];
                let clocal = cfull.rsplit(':').next().unwrap_or(cfull);
                if clocal == tag_lower {
                    return Some(xml_unescape(xml[content_start..cpos].trim()));
                }
                search = cname_end;
            }
            return None;
        }
        pos = name_end;
    }
    None
}

/// Resolves a relative controlURL against a base HTTP URL (`URLBase` or `location_url`).
pub fn resolve_url(base: &str, relative: &str) -> String {
    let rel = relative.trim();
    if rel.starts_with("http://") || rel.starts_with("https://") {
        return rel.to_string();
    }
    let b = base.trim();
    let Some((scheme, rest)) = b.split_once("://") else {
        return rel.to_string();
    };
    let (authority, path) = match rest.find('/') {
        Some(idx) => (&rest[..idx], &rest[idx..]),
        None => (rest, "/"),
    };
    if rel.starts_with('/') {
        format!("{scheme}://{authority}{rel}")
    } else {
        let dir = match path.rfind('/') {
            Some(idx) => &path[..=idx],
            None => "/",
        };
        format!("{scheme}://{authority}{dir}{rel}")
    }
}

/// Finds a UPnP service `controlURL` inside a device description XML.
pub fn find_service_control_url(xml: &str, base_url: &str, service_name: &str) -> Option<String> {
    let lower = xml.to_ascii_lowercase();
    let target = format!(":{}:", service_name.to_ascii_lowercase());
    let mut pos = 0;
    while let Some(rel) = lower[pos..].find("<service>") {
        let s_start = pos + rel;
        let s_end = lower[s_start..].find("</service>").map(|i| s_start + i + 10)?;
        let block = &xml[s_start..s_end];
        if let Some(st) = extract_xml_tag(block, "serviceType")
            && st.to_ascii_lowercase().contains(&target)
            && let Some(cu) = extract_xml_tag(block, "controlURL")
            && !cu.is_empty()
        {
            return Some(resolve_url(base_url, &cu));
        }
        pos = s_end;
    }
    None
}

fn extract_attr(tag_text: &str, attr: &str) -> Option<String> {
    let needle = format!("{attr}=\"");
    let idx = tag_text.find(&needle)?;
    let start = idx + needle.len();
    let end = tag_text[start..].find('"').map(|i| start + i)?;
    Some(xml_unescape(&tag_text[start..end]))
}

// --- SSDP Discovery ---

pub fn dlna_discover(timeout_ms: u64) -> Result<Vec<CastDevice>, String> {
    let socket = UdpSocket::bind((Ipv4Addr::UNSPECIFIED, 0))
        .map_err(|e| format!("SSDP bind failed: {e}"))?;
    let _ = socket.set_read_timeout(Some(Duration::from_millis(250)));
    let _ = socket.set_multicast_loop_v4(false);
    if let Ok(addr) = SSDP_ADDR.parse::<Ipv4Addr>() {
        let _ = socket.join_multicast_v4(&addr, &Ipv4Addr::UNSPECIFIED);
    }

    let dest = format!("{SSDP_ADDR}:{SSDP_PORT}");
    for target in [ST_MEDIA_RENDERER, ST_ZONE_PLAYER] {
        let req = format!(
            "M-SEARCH * HTTP/1.1\r\nHOST: {SSDP_ADDR}:{SSDP_PORT}\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: {target}\r\n\r\n"
        );
        let _ = socket.send_to(req.as_bytes(), &dest);
    }

    let deadline = Instant::now() + Duration::from_millis(timeout_ms.clamp(800, 8000));
    let mut locations: HashSet<String> = HashSet::new();
    let mut buf = [0u8; 4096];
    while Instant::now() < deadline {
        if let Ok((n, _)) = socket.recv_from(&mut buf) {
            let msg = String::from_utf8_lossy(&buf[..n]);
            for line in msg.lines() {
                if let Some((k, v)) = line.split_once(':')
                    && k.trim().eq_ignore_ascii_case("location")
                {
                    let loc = v.trim();
                    if loc.starts_with("http://") || loc.starts_with("https://") {
                        locations.insert(loc.to_string());
                    }
                }
            }
        }
    }
    if let Ok(addr) = SSDP_ADDR.parse::<Ipv4Addr>() {
        let _ = socket.leave_multicast_v4(&addr, &Ipv4Addr::UNSPECIFIED);
    }

    let mut handles = Vec::new();
    for loc in locations {
        handles.push(std::thread::spawn(move || resolve_device(&loc)));
    }
    let mut by_id: HashMap<String, CastDevice> = HashMap::new();
    for h in handles {
        if let Ok(Some(dev)) = h.join() {
            by_id.insert(dev.id.clone(), dev);
        }
    }
    let mut list: Vec<CastDevice> = by_id.into_values().collect();
    list.sort_by(|a, b| a.name.to_lowercase().cmp(&b.name.to_lowercase()));
    Ok(list)
}

fn resolve_device(location_url: &str) -> Option<CastDevice> {
    let resp = http_agent(3).get(location_url).call().ok()?;
    if resp.status() != 200 {
        return None;
    }
    let xml = resp.into_string().ok()?;
    let url_base = extract_xml_tag(&xml, "URLBase")
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| location_url.to_string());
    let control_url = find_service_control_url(&xml, &url_base, "AVTransport")?;
    let rendering_control_url = find_service_control_url(&xml, &url_base, "RenderingControl");
    let topology_control_url = find_service_control_url(&xml, &url_base, "ZoneGroupTopology");
    let group_rendering_control_url =
        find_service_control_url(&xml, &url_base, "GroupRenderingControl");
    let manufacturer = extract_xml_tag(&xml, "manufacturer").unwrap_or_default();
    let is_sonos =
        manufacturer.to_ascii_lowercase().contains("sonos") || topology_control_url.is_some();
    let friendly = extract_xml_tag(&xml, "friendlyName").unwrap_or_else(|| "Speaker".to_string());
    let room = if is_sonos {
        extract_xml_tag(&xml, "roomName").filter(|s| !s.is_empty())
    } else {
        None
    };
    let udn = extract_xml_tag(&xml, "UDN").unwrap_or_else(|| location_url.to_string());
    Some(CastDevice {
        id: udn,
        name: room.unwrap_or(friendly),
        backend: "dlna".to_string(),
        is_sonos,
        location_url: Some(location_url.to_string()),
        control_url: Some(control_url),
        rendering_control_url,
        topology_control_url,
        group_rendering_control_url,
    })
}

pub fn dlna_resolve_coordinator(device: &CastDevice) -> Result<CastDevice, String> {
    if !device.is_sonos {
        return Ok(device.clone());
    }
    let Some(topo_url) = device.topology_control_url.as_deref() else {
        return Ok(device.clone());
    };
    let reply = soap_call(topo_url, ZONE_GROUP_TOPOLOGY_TYPE, "GetZoneGroupState", "")?;
    let state_xml = extract_xml_tag(&reply, "ZoneGroupState")
        .ok_or_else(|| "Sonos did not return room topology.".to_string())?;
    let uuid = device.id.trim_start_matches("uuid:");

    let mut pos = 0;
    while let Some(rel) = state_xml[pos..].find("<ZoneGroup ") {
        let g_start = pos + rel;
        let g_end = match state_xml[g_start..].find("</ZoneGroup>") {
            Some(i) => g_start + i + 12,
            None => break,
        };
        let group = &state_xml[g_start..g_end];
        if group.contains(&format!("UUID=\"{uuid}\"")) {
            let gt = group.find('>').unwrap_or(group.len());
            let coord_id = extract_attr(&group[..gt], "Coordinator");
            let mut members = Vec::new();
            let mut mpos = 0;
            while let Some(mrel) = group[mpos..].find("<ZoneGroupMember ") {
                let ms = mpos + mrel;
                let me = group[ms..].find('>').map(|i| ms + i + 1).unwrap_or(group.len());
                members.push(&group[ms..me]);
                mpos = me;
            }
            let room_count = members.len();
            if let Some(cid) = coord_id {
                if cid == uuid {
                    let mut out = device.clone();
                    if room_count > 1 && !out.name.contains("rooms)") {
                        out.name = format!("{} ({room_count} rooms)", out.name);
                    }
                    return Ok(out);
                }
                if let Some(master_tag) = members
                    .into_iter()
                    .find(|m| extract_attr(m, "UUID").as_deref() == Some(cid.as_str()))
                    && let Some(loc) = extract_attr(master_tag, "Location")
                    && let Some(mut resolved) = resolve_device(&loc)
                {
                    resolved.id = device.id.clone();
                    resolved.name = if room_count > 1 {
                        format!("{} ({room_count} rooms)", device.name)
                    } else {
                        device.name.clone()
                    };
                    return Ok(resolved);
                }
            }
            break;
        }
        pos = g_end;
    }
    Ok(device.clone())
}

// --- SOAP Control ---

fn soap_call(
    control_url: &str,
    service_type: &str,
    action: &str,
    body_xml: &str,
) -> Result<String, String> {
    let envelope = format!(
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>\
<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">\
<s:Body><u:{action} xmlns:u=\"{service_type}\">{body_xml}</u:{action}></s:Body></s:Envelope>"
    );
    let resp = http_agent(8)
        .post(control_url)
        .set("Content-Type", "text/xml; charset=\"utf-8\"")
        .set("SOAPAction", &format!("\"{service_type}#{action}\""))
        .send_string(&envelope)
        .map_err(|e| format!("DLNA {action} failed: {e}"))?;
    resp.into_string()
        .map_err(|e| format!("DLNA {action} invalid reply: {e}"))
}

pub fn build_didl_metadata(
    media_url: &str,
    title: &str,
    artist: &str,
    album: &str,
    artwork_url: Option<&str>,
    content_type: &str,
    is_sonos: bool,
) -> String {
    let art = artwork_url
        .filter(|s| !s.is_empty())
        .map(|u| format!("<upnp:albumArtURI>{}</upnp:albumArtURI>", xml_escape(u)))
        .unwrap_or_default();
    let creator = if is_sonos {
        format!("<dc:creator>{}</dc:creator>", xml_escape(artist))
    } else {
        String::new()
    };
    let desc = if is_sonos {
        "<desc id=\"cdudn\" nameSpace=\"urn:schemas-rinconnetworks-com:metadata-1-0/\">RINCON_AssociatedZPUDN</desc>"
    } else {
        ""
    };
    format!(
        "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" \
xmlns:dc=\"http://purl.org/dc/elements/1.1/\" \
xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">\
<item id=\"1\" parentID=\"0\" restricted=\"1\">\
<dc:title>{}</dc:title>{creator}\
<upnp:class>object.item.audioItem.musicTrack</upnp:class>\
<upnp:artist>{}</upnp:artist>\
<upnp:album>{}</upnp:album>{art}\
<res protocolInfo=\"http-get:*:{}:*\">{}</res>{desc}\
</item></DIDL-Lite>",
        xml_escape(title),
        xml_escape(artist),
        xml_escape(album),
        xml_escape(content_type),
        xml_escape(media_url),
    )
}

#[allow(clippy::too_many_arguments)]
pub fn dlna_load(
    control_url: &str,
    media_url: &str,
    title: &str,
    artist: &str,
    album: &str,
    artwork_url: Option<&str>,
    content_type: &str,
    is_sonos: bool,
    autoplay: bool,
) -> Result<(), String> {
    let didl = build_didl_metadata(
        media_url,
        title,
        artist,
        album,
        artwork_url,
        content_type,
        is_sonos,
    );
    let body = format!(
        "<InstanceID>0</InstanceID><CurrentURI>{}</CurrentURI><CurrentURIMetaData>{}</CurrentURIMetaData>",
        xml_escape(media_url),
        xml_escape(&didl)
    );
    soap_call(control_url, AV_TRANSPORT_TYPE, "SetAVTransportURI", &body)?;
    if autoplay {
        let _ = dlna_play(control_url);
    }
    Ok(())
}

pub fn dlna_play(control_url: &str) -> Result<(), String> {
    soap_call(
        control_url,
        AV_TRANSPORT_TYPE,
        "Play",
        "<InstanceID>0</InstanceID><Speed>1</Speed>",
    )?;
    Ok(())
}

pub fn dlna_pause(control_url: &str) -> Result<(), String> {
    soap_call(control_url, AV_TRANSPORT_TYPE, "Pause", "<InstanceID>0</InstanceID>")?;
    Ok(())
}

pub fn dlna_stop(control_url: &str) -> Result<(), String> {
    soap_call(control_url, AV_TRANSPORT_TYPE, "Stop", "<InstanceID>0</InstanceID>")?;
    Ok(())
}

fn format_hms(ms: i64) -> String {
    let total = (ms.max(0)) / 1000;
    let h = total / 3600;
    let m = (total % 3600) / 60;
    let s = total % 60;
    format!("{h:02}:{m:02}:{s:02}")
}

fn parse_hms_ms(raw: &str) -> i64 {
    let parts: Vec<&str> = raw.trim().split(':').collect();
    if parts.len() != 3 {
        return 0;
    }
    let h: i64 = parts[0].parse().unwrap_or(0);
    let m: i64 = parts[1].parse().unwrap_or(0);
    let s: f64 = parts[2].parse().unwrap_or(0.0);
    ((h * 3600 + m * 60) as f64 * 1000.0 + s * 1000.0) as i64
}

pub fn dlna_seek(control_url: &str, position_ms: i64) -> Result<(), String> {
    let target = format_hms(position_ms);
    let body = format!(
        "<InstanceID>0</InstanceID><Unit>REL_TIME</Unit><Target>{target}</Target>"
    );
    soap_call(control_url, AV_TRANSPORT_TYPE, "Seek", &body)?;
    Ok(())
}

pub fn dlna_get_position(control_url: &str) -> Result<DlnaPositionInfo, String> {
    let pos_xml = soap_call(
        control_url,
        AV_TRANSPORT_TYPE,
        "GetPositionInfo",
        "<InstanceID>0</InstanceID>",
    )?;
    let rel = extract_xml_tag(&pos_xml, "RelTime").unwrap_or_default();
    let dur = extract_xml_tag(&pos_xml, "TrackDuration").unwrap_or_default();
    let info_xml = soap_call(
        control_url,
        AV_TRANSPORT_TYPE,
        "GetTransportInfo",
        "<InstanceID>0</InstanceID>",
    )
    .unwrap_or_default();
    let state = extract_xml_tag(&info_xml, "CurrentTransportState").unwrap_or_default();
    let playing = state.eq_ignore_ascii_case("PLAYING") || state.eq_ignore_ascii_case("TRANSITIONING");
    Ok(DlnaPositionInfo {
        position_ms: parse_hms_ms(&rel),
        duration_ms: parse_hms_ms(&dur),
        playing,
        transport_state: state,
    })
}

pub fn dlna_get_volume(
    rendering_control_url: Option<&str>,
    group_rendering_control_url: Option<&str>,
) -> Result<Option<f64>, String> {
    if let Some(group_url) = group_rendering_control_url.filter(|s| !s.is_empty()) {
        let reply = soap_call(
            group_url,
            GROUP_RENDERING_CONTROL_TYPE,
            "GetGroupVolume",
            "<InstanceID>0</InstanceID>",
        )?;
        let vol = extract_xml_tag(&reply, "CurrentVolume")
            .and_then(|v| v.parse::<f64>().ok())
            .map(|v| (v / 100.0).clamp(0.0, 1.0));
        return Ok(vol);
    }
    let Some(rc_url) = rendering_control_url.filter(|s| !s.is_empty()) else {
        return Ok(None);
    };
    let reply = soap_call(
        rc_url,
        RENDERING_CONTROL_TYPE,
        "GetVolume",
        "<InstanceID>0</InstanceID><Channel>Master</Channel>",
    )?;
    let vol = extract_xml_tag(&reply, "CurrentVolume")
        .and_then(|v| v.parse::<f64>().ok())
        .map(|v| (v / 100.0).clamp(0.0, 1.0));
    Ok(vol)
}

pub fn dlna_set_volume(
    rendering_control_url: Option<&str>,
    group_rendering_control_url: Option<&str>,
    volume: f64,
) -> Result<(), String> {
    let pct = (volume.clamp(0.0, 1.0) * 100.0).round() as i32;
    if let Some(group_url) = group_rendering_control_url.filter(|s| !s.is_empty()) {
        let body = format!("<InstanceID>0</InstanceID><DesiredVolume>{pct}</DesiredVolume>");
        soap_call(group_url, GROUP_RENDERING_CONTROL_TYPE, "SetGroupVolume", &body)?;
        return Ok(());
    }
    let rc_url = rendering_control_url
        .filter(|s| !s.is_empty())
        .ok_or_else(|| "This speaker does not expose volume control.".to_string())?;
    let body = format!(
        "<InstanceID>0</InstanceID><Channel>Master</Channel><DesiredVolume>{pct}</DesiredVolume>"
    );
    soap_call(rc_url, RENDERING_CONTROL_TYPE, "SetVolume", &body)?;
    Ok(())
}

// --- Embedded LAN HTTP Content Server ---

#[derive(Clone)]
enum ServedEntry {
    File {
        path: String,
        content_type: String,
    },
    Relay {
        url: String,
        headers: HashMap<String, String>,
        content_type: String,
    },
}

struct ContentServerState {
    port: u16,
    entries: HashMap<String, ServedEntry>,
}

static CONTENT_SERVER: OnceLock<Mutex<Option<ContentServerState>>> = OnceLock::new();

fn server_slot() -> &'static Mutex<Option<ContentServerState>> {
    CONTENT_SERVER.get_or_init(|| Mutex::new(None))
}

fn lan_ipv4() -> Option<Ipv4Addr> {
    let sock = UdpSocket::bind((Ipv4Addr::UNSPECIFIED, 0)).ok()?;
    for target in ["8.8.8.8:80", "1.1.1.1:80", "192.168.1.1:80"] {
        if sock.connect(target).is_ok()
            && let Ok(local) = sock.local_addr()
            && let IpAddr::V4(v4) = local.ip()
            && !v4.is_loopback()
        {
            return Some(v4);
        }
    }
    None
}

fn ensure_server_started() -> Result<u16, String> {
    let mut guard = server_slot().lock();
    if let Some(st) = guard.as_ref() {
        return Ok(st.port);
    }
    let listener = TcpListener::bind("0.0.0.0:0")
        .map_err(|e| format!("Cast HTTP server bind failed: {e}"))?;
    let port = listener
        .local_addr()
        .map_err(|e| e.to_string())?
        .port();
    *guard = Some(ContentServerState {
        port,
        entries: HashMap::new(),
    });
    drop(guard);

    std::thread::spawn(move || {
        for stream in listener.incoming().flatten() {
            std::thread::spawn(move || {
                let _ = handle_http_client(stream);
            });
        }
    });
    Ok(port)
}

pub fn publish_file(
    file_path: &str,
    filename: &str,
    content_type: &str,
) -> Result<String, String> {
    let port = ensure_server_started()?;
    let ip = lan_ipv4().ok_or_else(|| "Could not determine device LAN IPv4 address.".to_string())?;
    let token = Uuid::new_v4().simple().to_string();
    {
        let mut guard = server_slot().lock();
        if let Some(st) = guard.as_mut() {
            if st.entries.len() > 64 {
                st.entries.clear();
            }
            st.entries.insert(
                token.clone(),
                ServedEntry::File {
                    path: file_path.to_string(),
                    content_type: content_type.to_string(),
                },
            );
        }
    }
    Ok(format!("http://{ip}:{port}/{token}/{}", percent_encode(filename)))
}

pub fn publish_relay(
    remote_url: &str,
    filename: &str,
    headers: HashMap<String, String>,
    content_type: &str,
) -> Result<String, String> {
    let port = ensure_server_started()?;
    let ip = lan_ipv4().ok_or_else(|| "Could not determine device LAN IPv4 address.".to_string())?;
    let token = Uuid::new_v4().simple().to_string();
    {
        let mut guard = server_slot().lock();
        if let Some(st) = guard.as_mut() {
            if st.entries.len() > 64 {
                st.entries.clear();
            }
            st.entries.insert(
                token.clone(),
                ServedEntry::Relay {
                    url: remote_url.to_string(),
                    headers,
                    content_type: content_type.to_string(),
                },
            );
        }
    }
    Ok(format!("http://{ip}:{port}/{token}/{}", percent_encode(filename)))
}

pub fn parse_range_header(header: &str, total: u64) -> Option<(u64, u64)> {
    let raw = header.trim().strip_prefix("bytes=")?;
    let (s, e) = raw.split_once('-')?;
    if total == 0 {
        return None;
    }
    let start: u64 = s.trim().parse().unwrap_or(0);
    let end: u64 = if e.trim().is_empty() {
        total - 1
    } else {
        e.trim().parse::<u64>().ok()?.min(total - 1)
    };
    if start > end || start >= total {
        return None;
    }
    Some((start, end))
}

fn handle_http_client(mut stream: TcpStream) -> Result<(), String> {
    let _ = stream.set_read_timeout(Some(Duration::from_secs(10)));
    let _ = stream.set_write_timeout(Some(Duration::from_secs(30)));
    let reader_stream = stream.try_clone().map_err(|e| e.to_string())?;
    let mut reader = BufReader::new(reader_stream);
    let mut req_line = String::new();
    if reader.read_line(&mut req_line).map_err(|e| e.to_string())? == 0 {
        return Ok(());
    }
    let parts: Vec<&str> = req_line.split_whitespace().collect();
    if parts.len() < 2 {
        return Ok(());
    }
    let method = parts[0].to_ascii_uppercase();
    let path = parts[1];
    let mut range_hdr: Option<String> = None;
    loop {
        let mut line = String::new();
        if reader.read_line(&mut line).unwrap_or(0) == 0 || line == "\r\n" || line == "\n" {
            break;
        }
        if let Some((k, v)) = line.split_once(':')
            && k.trim().eq_ignore_ascii_case("range")
        {
            range_hdr = Some(v.trim().to_string());
        }
    }

    let token = path.trim_start_matches('/').split('/').next().unwrap_or("");
    let entry = {
        let guard = server_slot().lock();
        guard.as_ref().and_then(|s| s.entries.get(token).cloned())
    };
    let Some(entry) = entry else {
        let _ = stream.write_all(b"HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
        return Ok(());
    };

    match entry {
        ServedEntry::File { path: fp, content_type } => {
            let mut file = std::fs::File::open(&fp).map_err(|_| {
                let _ = stream.write_all(b"HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
                "file missing".to_string()
            })?;
            let total = file.metadata().map_err(|e| e.to_string())?.len();
            if let Some(ref rh) = range_hdr
                && let Some((start, end)) = parse_range_header(rh, total)
            {
                let len = end - start + 1;
                let hdr = format!(
                    "HTTP/1.1 206 Partial Content\r\nContent-Type: {content_type}\r\nAccept-Ranges: bytes\r\nContent-Range: bytes {start}-{end}/{total}\r\nContent-Length: {len}\r\nConnection: close\r\n\r\n"
                );
                let _ = stream.write_all(hdr.as_bytes());
                if method != "HEAD" {
                    file.seek(SeekFrom::Start(start)).map_err(|e| e.to_string())?;
                    copy_limited(&mut file, &mut stream, len);
                }
            } else {
                let hdr = format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: {content_type}\r\nAccept-Ranges: bytes\r\nContent-Length: {total}\r\nConnection: close\r\n\r\n"
                );
                let _ = stream.write_all(hdr.as_bytes());
                if method != "HEAD" {
                    copy_limited(&mut file, &mut stream, total);
                }
            }
        }
        ServedEntry::Relay { url, headers, content_type } => {
            let mut req = http_agent(25).request(&method, &url);
            for (k, v) in &headers {
                req = req.set(k, v);
            }
            if let Some(ref rh) = range_hdr {
                req = req.set("Range", rh);
            }
            let resp = match req.call() {
                Ok(r) => r,
                Err(_) => {
                    let _ = stream.write_all(b"HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
                    return Ok(());
                }
            };
            let status = resp.status();
            let ct = resp.header("Content-Type").unwrap_or(&content_type).to_string();
            let cl = resp.header("Content-Length").map(|s| s.to_string());
            let cr = resp.header("Content-Range").map(|s| s.to_string());
            let mut hdr = format!(
                "HTTP/1.1 {status} {}\r\nContent-Type: {ct}\r\nAccept-Ranges: bytes\r\n",
                if status == 206 { "Partial Content" } else { "OK" }
            );
            if let Some(v) = cr {
                hdr.push_str(&format!("Content-Range: {v}\r\n"));
            }
            if let Some(v) = cl {
                hdr.push_str(&format!("Content-Length: {v}\r\n"));
            }
            hdr.push_str("Connection: close\r\n\r\n");
            let _ = stream.write_all(hdr.as_bytes());
            if method != "HEAD" {
                let mut body = resp.into_reader();
                let mut buf = [0u8; 32 * 1024];
                while let Ok(n) = body.read(&mut buf) {
                    if n == 0 || stream.write_all(&buf[..n]).is_err() {
                        break;
                    }
                }
            }
        }
    }
    Ok(())
}

fn copy_limited(reader: &mut impl Read, writer: &mut impl Write, mut remaining: u64) {
    let mut buf = [0u8; 32 * 1024];
    while remaining > 0 {
        let want = (remaining as usize).min(buf.len());
        match reader.read(&mut buf[..want]) {
            Ok(0) | Err(_) => break,
            Ok(n) => {
                if writer.write_all(&buf[..n]).is_err() {
                    break;
                }
                remaining -= n as u64;
            }
        }
    }
}

pub fn handle_json_device(val: &Value) -> Result<CastDevice, String> {
    serde_json::from_value(val.clone()).map_err(|e| format!("invalid CastDevice JSON: {e}"))
}

pub fn server_url_json(url: String) -> Value {
    json!({ "url": url })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn didl_metadata_escapes_xml_and_adds_sonos_descriptor() {
        let xml = build_didl_metadata(
            "http://192.168.1.5:8080/tok/a&b.flac",
            "Track <1>",
            "A & B",
            "Album \"X\"",
            Some("http://192.168.1.5:8080/cov.jpg"),
            "audio/flac",
            true,
        );
        assert!(xml.contains("Track &lt;1&gt;"));
        assert!(xml.contains("A &amp; B"));
        assert!(xml.contains("Album &quot;X&quot;"));
        assert!(xml.contains("<dc:creator>A &amp; B</dc:creator>"));
        assert!(xml.contains("RINCON_AssociatedZPUDN"));
    }

    #[test]
    fn range_header_parses_open_and_bounded_ranges() {
        assert_eq!(parse_range_header("bytes=0-99", 500), Some((0, 99)));
        assert_eq!(parse_range_header("bytes=200-", 500), Some((200, 499)));
        assert_eq!(parse_range_header("bytes=600-", 500), None);
        assert_eq!(parse_range_header("bytes=50-10", 500), None);
    }

    #[test]
    fn url_resolution_handles_absolute_root_and_relative_paths() {
        assert_eq!(
            resolve_url("http://192.168.1.20:1400/xml/device_description.xml", "/MediaRenderer/AVTransport/Control"),
            "http://192.168.1.20:1400/MediaRenderer/AVTransport/Control"
        );
        assert_eq!(
            resolve_url("http://192.168.1.20:1400/xml/device_description.xml", "ctrl/av"),
            "http://192.168.1.20:1400/xml/ctrl/av"
        );
        assert_eq!(
            resolve_url("http://192.168.1.20:1400/", "https://example.com/x"),
            "https://example.com/x"
        );
    }

    #[test]
    fn xml_service_extraction_finds_sonos_control_urls() {
        let sample = r#"
        <root><device>
          <friendlyName>192.168.1.20 - Sonos One</friendlyName>
          <roomName>Living Room</roomName>
          <manufacturer>Sonos, Inc.</manufacturer>
          <UDN>uuid:RINCON_AAA111</UDN>
          <serviceList>
            <service>
              <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
              <controlURL>/MediaRenderer/AVTransport/Control</controlURL>
            </service>
            <service>
              <serviceType>urn:schemas-upnp-org:service:GroupRenderingControl:1</serviceType>
              <controlURL>/MediaRenderer/GroupRenderingControl/Control</controlURL>
            </service>
          </serviceList>
        </device></root>"#;
        assert_eq!(extract_xml_tag(sample, "roomName").as_deref(), Some("Living Room"));
        assert_eq!(
            find_service_control_url(sample, "http://192.168.1.20:1400/xml/device_description.xml", "AVTransport").as_deref(),
            Some("http://192.168.1.20:1400/MediaRenderer/AVTransport/Control")
        );
        assert_eq!(
            find_service_control_url(sample, "http://192.168.1.20:1400/xml/device_description.xml", "GroupRenderingControl").as_deref(),
            Some("http://192.168.1.20:1400/MediaRenderer/GroupRenderingControl/Control")
        );
    }
}
