import SwiftUI

struct DevicesLinkView: View {
    @EnvironmentObject var app: AppState
    @State private var manualHost = ""
    @State private var desktopSearch = ""
    @State private var remoteSubTab = 0

    var body: some View {
        let accent = app.accentTheme.primaryColor
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Devices & Handoff")
                            .font(.system(size: 28, weight: .bold))
                            .foregroundColor(.white)
                        Text("Lokal Link v2 • Opt-in LAN Discovery & Remote")
                            .font(.system(size: 12))
                            .foregroundColor(.gray)
                    }
                    Spacer()
                    Button {
                        app.toggleLinkDiscovery()
                    } label: {
                        Label(app.linkDiscoveryRunning ? "Listening" : "Discover", systemImage: "dot.radiowaves.left.and.right")
                            .font(.system(size: 12, weight: .bold))
                            .foregroundColor(app.linkDiscoveryRunning ? .green : accent)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 8)
                            .obsidianGlass(cornerRadius: 14, highlight: app.linkDiscoveryRunning ? .green : accent)
                    }
                }

                if let msg = app.linkStatusMessage {
                    Text(msg)
                        .font(.system(size: 12))
                        .foregroundColor(.cyan)
                }

                // Connected Desktop Remote + 1-Tap Seamless Handoff
                if app.remoteState.connected {
                    connectedDesktopCard(accent: accent)
                }

                // Discovered LAN Devices
                Text("Discovered on LAN (UDP 47832)")
                    .font(.system(size: 16, weight: .bold))
                    .foregroundColor(.white)

                if app.discoveredDevices.isEmpty {
                    Text("Tap Discover to listen for Lokal Desktop 1.1.0 beacons on your Wi-Fi network, or connect manually below.")
                        .font(.system(size: 13))
                        .foregroundColor(.gray)
                } else {
                    ForEach(app.discoveredDevices) { dev in
                        HStack(spacing: 12) {
                            Image(systemName: "desktopcomputer")
                                .font(.system(size: 24))
                                .foregroundColor(accent)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(dev.name).font(.system(size: 15, weight: .semibold)).foregroundColor(.white)
                                Text("\(dev.host):\(dev.port) • \(dev.title ?? "Ready")\(dev.pinRequired ? " • PIN" : "")")
                                    .font(.system(size: 12))
                                    .foregroundColor(.gray)
                                    .lineLimit(1)
                            }
                            Spacer()
                            Text("CONNECT")
                                .font(.system(size: 11, weight: .bold))
                                .foregroundColor(accent)
                        }
                        .padding(14)
                        .obsidianGlass(cornerRadius: 16)
                        .onTapGesture { app.connectDesktop(hostOrUrl: dev.baseUrl) }
                    }
                }

                // Manual Connection
                VStack(alignment: .leading, spacing: 10) {
                    Text("Manual Desktop Connection")
                        .font(.system(size: 16, weight: .bold))
                        .foregroundColor(.white)
                    TextField("192.168.1.42 or 192.168.1.42:47831", text: $manualHost)
                        .textFieldStyle(.plain)
                        .foregroundColor(.white)
                        .padding(12)
                        .background(Color.white.opacity(0.06))
                        .cornerRadius(12)
                        .autocorrectionDisabled()
                        .textInputAutocapitalization(.never)

                    TextField("Optional 6-digit PIN", text: $app.remotePin)
                        .textFieldStyle(.plain)
                        .foregroundColor(.white)
                        .padding(12)
                        .background(Color.white.opacity(0.06))
                        .cornerRadius(12)
                        .keyboardType(.numberPad)

                    Button {
                        app.connectDesktop(hostOrUrl: manualHost, pin: app.remotePin)
                    } label: {
                        Text("Connect to Desktop")
                            .font(.system(size: 15, weight: .bold))
                            .foregroundColor(.black)
                            .frame(maxWidth: .infinity)
                            .padding(12)
                            .background(accent)
                            .cornerRadius(14)
                    }
                }
                .padding(16)
                .obsidianGlass(cornerRadius: 20)
            }
            .padding(.horizontal, 16)
            .padding(.top, 12)
            .padding(.bottom, 130)
        }
        .background(app.accentTheme.backgroundColor.ignoresSafeArea())
    }

    @ViewBuilder
    private func connectedDesktopCard(accent: Color) -> some View {
        let rs = app.remoteState
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                Circle().fill(Color.green).frame(width: 9, height: 9)
                VStack(alignment: .leading) {
                    Text(rs.deviceName).font(.system(size: 16, weight: .bold)).foregroundColor(.white)
                    Text(rs.baseUrl).font(.system(size: 11)).foregroundColor(.gray)
                }
                Spacer()
                Button("Disconnect") { app.disconnectDesktop() }
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundColor(.red)
            }

            // 1-Tap Seamless Handoff Bar
            HStack(spacing: 10) {
                Button {
                    app.handoffPullToPhone()
                } label: {
                    Label("Play on iPhone", systemImage: "iphone")
                        .font(.system(size: 13, weight: .bold))
                        .foregroundColor(.black)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 10)
                        .background(accent)
                        .cornerRadius(12)
                }
                .disabled(app.isHandoffBusy)

                Button {
                    app.handoffPushToDesktop()
                } label: {
                    Label("Send to Desktop", systemImage: "desktopcomputer")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundColor(.white)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 10)
                        .obsidianGlass(cornerRadius: 12, highlight: .cyan)
                }
                .disabled(app.isHandoffBusy || app.currentTrack == nil)
            }

            // Live Desktop Track + Smooth Timeline Scrubber
            HStack(spacing: 12) {
                TrackArtworkView(urlString: rs.artworkUrl, size: 54, cornerRadius: 12, accent: accent)
                VStack(alignment: .leading, spacing: 2) {
                    Text(rs.title.isEmpty ? "Idle on Desktop" : rs.title)
                        .font(.system(size: 15, weight: .bold))
                        .foregroundColor(.white)
                        .lineLimit(1)
                    Text(rs.artist.isEmpty ? rs.album : rs.artist)
                        .font(.system(size: 12))
                        .foregroundColor(.gray)
                        .lineLimit(1)
                }
                Spacer()
                Button { app.sendDesktopCommand("toggle_like") } label: {
                    Image(systemName: rs.liked ? "heart.fill" : "heart")
                        .foregroundColor(rs.liked ? accent : .gray)
                }
            }

            TimelineView(.periodic(from: .now, by: 0.05)) { context in
                let elapsedMs = rs.playing ? Int64(max(0, context.date.timeIntervalSince(rs.syncedAt) * 1000.0 * Double(rs.speed))) : 0
                let displayPos = min(max(rs.durationMs, rs.positionMs), rs.positionMs + elapsedMs)
                let dur = max(1, rs.durationMs)
                let frac = min(1.0, max(0.0, Double(displayPos) / Double(dur)))

                VStack(spacing: 4) {
                    Slider(
                        value: Binding(
                            get: { frac },
                            set: { newVal in
                                app.sendDesktopCommand("seek", args: ["position_ms": Int64(newVal * Double(dur))])
                            }
                        ),
                        in: 0...1
                    )
                    .tint(accent)
                    HStack {
                        Text(formatTimeMs(displayPos)).font(.system(size: 11)).foregroundColor(.gray)
                        Spacer()
                        Text(formatTimeMs(rs.durationMs)).font(.system(size: 11)).foregroundColor(.gray)
                    }
                }
            }

            HStack(spacing: 26) {
                Button { app.sendDesktopCommand("toggle_shuffle") } label: {
                    Image(systemName: "shuffle").foregroundColor(rs.shuffle ? accent : .gray)
                }
                Button { app.sendDesktopCommand("previous") } label: {
                    Image(systemName: "backward.fill").font(.system(size: 22)).foregroundColor(.white)
                }
                Button { app.sendDesktopCommand("toggle") } label: {
                    Image(systemName: rs.playing ? "pause.circle.fill" : "play.circle.fill")
                        .font(.system(size: 46))
                        .foregroundColor(accent)
                }
                Button { app.sendDesktopCommand("next") } label: {
                    Image(systemName: "forward.fill").font(.system(size: 22)).foregroundColor(.white)
                }
                Button { app.sendDesktopCommand("cycle_repeat") } label: {
                    Image(systemName: "repeat").foregroundColor(rs.repeatMode != "off" ? accent : .gray)
                }
            }
            .frame(maxWidth: .infinity)

            HStack {
                Image(systemName: "speaker.wave.2.fill").foregroundColor(.gray)
                Slider(
                    value: Binding(
                        get: { Double(rs.volume) },
                        set: { v in app.sendDesktopCommand("volume", args: ["volume": v]) }
                    ),
                    in: 0...1
                )
                .tint(accent)
                Text("\(Int(rs.volume * 100))%").font(.system(size: 11)).foregroundColor(.gray)
            }

            Picker("Remote View", selection: $remoteSubTab) {
                Text("Remote").tag(0)
                Text("Queue (\(app.remoteQueue.count))").tag(1)
                Text("Desktop Library").tag(2)
            }
            .pickerStyle(.segmented)

            if remoteSubTab == 1 {
                ForEach(Array(app.remoteQueue.enumerated()), id: \.offset) { idx, item in
                    HStack {
                        VStack(alignment: .leading) {
                            Text(item.title).foregroundColor(item.isCurrent ? accent : .white).font(.system(size: 13, weight: .semibold)).lineLimit(1)
                            Text(item.artist).foregroundColor(.gray).font(.system(size: 11)).lineLimit(1)
                        }
                        Spacer()
                        Button { app.sendDesktopCommand("queue_remove", args: ["index": idx]) } label: {
                            Image(systemName: "xmark").foregroundColor(.gray)
                        }
                    }
                    .padding(10)
                    .background(Color.white.opacity(0.04))
                    .cornerRadius(10)
                    .onTapGesture { app.sendDesktopCommand("queue_jump", args: ["index": idx]) }
                }
            } else if remoteSubTab == 2 {
                TextField("Search Desktop library…", text: $desktopSearch)
                    .textFieldStyle(.plain)
                    .foregroundColor(.white)
                    .padding(10)
                    .background(Color.white.opacity(0.06))
                    .cornerRadius(10)
                    .onChange(of: desktopSearch) { q in app.searchDesktopLibrary(q) }

                ForEach(app.remoteLibraryResults) { item in
                    HStack {
                        VStack(alignment: .leading) {
                            Text(item.title).foregroundColor(.white).font(.system(size: 13, weight: .semibold)).lineLimit(1)
                            Text(item.artist).foregroundColor(.gray).font(.system(size: 11)).lineLimit(1)
                        }
                        Spacer()
                        Image(systemName: "play.fill").foregroundColor(accent)
                    }
                    .padding(10)
                    .background(Color.white.opacity(0.04))
                    .cornerRadius(10)
                    .onTapGesture { app.sendDesktopCommand("play_track_id", args: ["track_id": item.id]) }
                }
            }
        }
        .padding(16)
        .obsidianGlass(cornerRadius: 22, highlight: accent)
    }
}
