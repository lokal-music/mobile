import SwiftUI
import UIKit
import UniformTypeIdentifiers

private enum LibraryDetailTarget: Identifiable {
    case album(name: String, artist: String, tracks: [Track])
    case artist(name: String, tracks: [Track])
    case playlist(PlaylistModel)

    var id: String {
        switch self {
        case .album(let name, let artist, _): return "album_\(artist)_\(name)"
        case .artist(let name, _): return "artist_\(name)"
        case .playlist(let pl): return "playlist_\(pl.id)"
        }
    }
}

struct LibraryView: View {
    @EnvironmentObject var app: AppState
    @State private var selectedTab = 0
    @State private var showImporter = false
    @State private var showNewPlaylist = false
    @State private var newPlaylistName = ""
    @State private var activeDetail: LibraryDetailTarget? = nil

    private let tabs = ["Songs", "Albums", "Artists", "Playlists"]
    private let albumGridColumns = [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)]

    private var groupedAlbums: [(String, [Track])] {
        Dictionary(grouping: app.filteredTracks, by: { $0.album.isEmpty ? "Unknown Album" : $0.album })
            .sorted { $0.key.localizedCaseInsensitiveCompare($1.key) == .orderedAscending }
    }

    private var groupedArtists: [(String, [Track])] {
        Dictionary(grouping: app.filteredTracks, by: { $0.artist.isEmpty ? "Unknown Artist" : $0.artist })
            .sorted { $0.key.localizedCaseInsensitiveCompare($1.key) == .orderedAscending }
    }

    var body: some View {
        let accent = app.accentTheme.primaryColor
        let cardFill = app.accentTheme.cardColor

        VStack(spacing: 12) {
            // Header
            HStack(alignment: .center) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Library")
                        .font(.system(size: 30, weight: .bold))
                        .foregroundColor(.white)
                    Text("\(app.tracks.count) songs · \(groupedAlbums.count) albums · \(groupedArtists.count) artists")
                        .font(.system(size: 12))
                        .foregroundColor(Color(red: 0.58, green: 0.60, blue: 0.68))
                }
                Spacer()
                if !app.tracks.isEmpty {
                    Button {
                        let pool = app.filteredTracks.isEmpty ? app.tracks : app.filteredTracks
                        app.playSmartShuffled(pool, source: "Library Shuffle")
                    } label: {
                        Image(systemName: "shuffle")
                            .font(.system(size: 14, weight: .bold))
                            .foregroundColor(accent)
                            .frame(width: 36, height: 36)
                            .background(accent.opacity(0.16))
                            .overlay(Circle().stroke(accent.opacity(0.4), lineWidth: 1))
                            .clipShape(Circle())
                    }
                    .buttonStyle(.plain)
                }
                Button {
                    showImporter = true
                } label: {
                    Image(systemName: "plus")
                        .font(.system(size: 14, weight: .bold))
                        .foregroundColor(.black)
                        .frame(width: 36, height: 36)
                        .background(accent)
                        .clipShape(Circle())
                }
                .buttonStyle(.plain)
                Button {
                    app.scanDocumentsLibrary()
                } label: {
                    Image(systemName: "arrow.clockwise")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundColor(app.isScanning ? accent : Color(red: 0.62, green: 0.64, blue: 0.72))
                        .frame(width: 36, height: 36)
                        .background(cardFill)
                        .overlay(Circle().stroke(Color.white.opacity(0.09), lineWidth: 1))
                        .clipShape(Circle())
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal, 16)
            .padding(.top, 12)

            // Floating Search Capsule
            HStack(spacing: 8) {
                Image(systemName: "magnifyingglass")
                    .foregroundColor(accent)
                    .font(.system(size: 15, weight: .semibold))
                TextField("Search songs, albums, artists…", text: Binding(
                    get: { app.searchQuery },
                    set: { app.updateSearch($0) }
                ))
                .foregroundColor(.white)
                .font(.system(size: 14))
                .autocorrectionDisabled()
                if !app.searchQuery.isEmpty {
                    Button { app.updateSearch("") } label: {
                        Image(systemName: "xmark.circle.fill")
                            .foregroundColor(.gray)
                    }
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 11)
            .background(cardFill)
            .overlay(Capsule().stroke(Color.white.opacity(0.09), lineWidth: 1))
            .clipShape(Capsule())
            .padding(.horizontal, 16)

            // Animated Segmented Pill Bar
            HStack(spacing: 4) {
                ForEach(0..<tabs.count, id: \.self) { idx in
                    let selected = selectedTab == idx
                    Button {
                        withAnimation(.spring(response: 0.28, dampingFraction: 0.8)) {
                            selectedTab = idx
                        }
                    } label: {
                        Text(tabs[idx])
                            .font(.system(size: 12, weight: .bold))
                            .foregroundColor(selected ? Color(red: 0.04, green: 0.04, blue: 0.06) : Color(red: 0.60, green: 0.62, blue: 0.70))
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 8)
                            .background(Capsule().fill(selected ? accent : Color.clear))
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(4)
            .background(cardFill)
            .overlay(Capsule().stroke(Color.white.opacity(0.08), lineWidth: 1))
            .clipShape(Capsule())
            .padding(.horizontal, 16)

            // Content Area
            ScrollView(showsIndicators: false) {
                if selectedTab == 0 {
                    // Songs
                    LazyVStack(spacing: 2) {
                        ForEach(Array(app.filteredTracks.enumerated()), id: \.element.id) { idx, track in
                            TrackRowView(
                                track: track,
                                isActive: app.currentTrack?.id == track.id,
                                accent: accent,
                                onTap: { app.playQueue(app.filteredTracks, startIndex: idx, source: "Library") },
                                onLike: { app.toggleLike(track.id) },
                                onPlayNext: { app.playNext(track) },
                                onAddQueue: { app.addToQueue(track) },
                                onViewAlbum: { albumName in
                                    let matching = app.tracks.filter { $0.album.caseInsensitiveCompare(albumName) == .orderedSame }
                                    if !matching.isEmpty {
                                        activeDetail = .album(
                                            name: matching[0].album,
                                            artist: matching[0].artist,
                                            tracks: matching
                                        )
                                    }
                                }
                            )
                        }
                    }
                    .padding(.horizontal, 12)
                    .padding(.bottom, 165)
                } else if selectedTab == 1 {
                    // Albums — 2-Column Visual Grid
                    LazyVGrid(columns: albumGridColumns, spacing: 12) {
                        ForEach(groupedAlbums, id: \.0) { albumName, albumTracks in
                            let artistName = albumTracks.first?.artist ?? "Unknown Artist"
                            let artUri = albumTracks.first(where: { $0.artworkUri != nil })?.artworkUri
                            VStack(alignment: .leading, spacing: 8) {
                                ZStack(alignment: .bottomTrailing) {
                                    TrackArtworkView(
                                        urlString: artUri,
                                        size: 152,
                                        cornerRadius: 14,
                                        accent: accent,
                                        seed: "\(artistName):\(albumName)"
                                    )
                                    .frame(maxWidth: .infinity)
                                    Text("\(albumTracks.count)")
                                        .font(.system(size: 10, weight: .bold))
                                        .foregroundColor(accent)
                                        .padding(.horizontal, 7)
                                        .padding(.vertical, 3)
                                        .background(Color.black.opacity(0.75))
                                        .clipShape(Capsule())
                                        .padding(6)
                                }
                                Text(albumName)
                                    .font(.system(size: 14, weight: .semibold))
                                    .foregroundColor(.white)
                                    .lineLimit(1)
                                Text(artistName)
                                    .font(.system(size: 12))
                                    .foregroundColor(Color(red: 0.58, green: 0.60, blue: 0.68))
                                    .lineLimit(1)
                            }
                            .padding(10)
                            .obsidianCard(cornerRadius: 18, fill: cardFill)
                            .onTapGesture {
                                activeDetail = .album(name: albumName, artist: artistName, tracks: albumTracks)
                            }
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.bottom, 165)
                } else if selectedTab == 2 {
                    // Artists
                    LazyVStack(spacing: 10) {
                        ForEach(groupedArtists, id: \.0) { artistName, artistTracks in
                            let albumCount = Set(artistTracks.map { $0.album }).count
                            let tint = ambientColorForSeed(artistName, fallback: accent)
                            HStack(spacing: 12) {
                                ZStack {
                                    Circle()
                                        .fill(LinearGradient(colors: [tint.opacity(0.36), app.accentTheme.elevatedColor], startPoint: .topLeading, endPoint: .bottomTrailing))
                                        .frame(width: 46, height: 46)
                                        .overlay(Circle().stroke(tint.opacity(0.45), lineWidth: 1))
                                    Text(String(artistName.trimmingCharacters(in: .whitespaces).prefix(1)).uppercased())
                                        .font(.system(size: 18, weight: .bold))
                                        .foregroundColor(.white)
                                }
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(artistName)
                                        .font(.system(size: 15, weight: .semibold))
                                        .foregroundColor(.white)
                                        .lineLimit(1)
                                    Text("\(albumCount) album\(albumCount == 1 ? "" : "s") · \(artistTracks.count) songs")
                                        .font(.system(size: 12))
                                        .foregroundColor(Color(red: 0.58, green: 0.60, blue: 0.68))
                                }
                                Spacer()
                                Image(systemName: "chevron.right")
                                    .font(.system(size: 13, weight: .semibold))
                                    .foregroundColor(Color(red: 0.45, green: 0.47, blue: 0.56))
                            }
                            .padding(12)
                            .obsidianCard(cornerRadius: 18, fill: cardFill)
                            .onTapGesture {
                                activeDetail = .artist(name: artistName, tracks: artistTracks)
                            }
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.bottom, 165)
                } else {
                    // Playlists
                    LazyVStack(spacing: 10) {
                        Button {
                            showNewPlaylist = true
                        } label: {
                            Label("New Playlist", systemImage: "plus.circle.fill")
                                .font(.system(size: 14, weight: .bold))
                                .foregroundColor(Color(red: 0.04, green: 0.04, blue: 0.06))
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 12)
                                .background(accent)
                                .clipShape(Capsule())
                        }
                        .buttonStyle(.plain)

                        ForEach(app.playlists) { pl in
                            HStack(spacing: 12) {
                                ZStack {
                                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                                        .fill(accent.opacity(0.14))
                                        .frame(width: 44, height: 44)
                                    Image(systemName: "music.note.list")
                                        .foregroundColor(accent)
                                }
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(pl.name)
                                        .font(.system(size: 15, weight: .semibold))
                                        .foregroundColor(.white)
                                    Text("\(pl.trackCount) songs")
                                        .font(.system(size: 12))
                                        .foregroundColor(Color(red: 0.58, green: 0.60, blue: 0.68))
                                }
                                Spacer()
                                Image(systemName: "chevron.right")
                                    .font(.system(size: 13, weight: .semibold))
                                    .foregroundColor(Color(red: 0.45, green: 0.47, blue: 0.56))
                            }
                            .padding(12)
                            .obsidianCard(cornerRadius: 18, fill: cardFill)
                            .onTapGesture {
                                activeDetail = .playlist(pl)
                            }
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.bottom, 165)
                }
            }
        }
        .background(app.accentTheme.backgroundColor.ignoresSafeArea())
        .sheet(isPresented: $showImporter) {
            AudioDocumentPicker { urls in app.importAudioFiles(urls) }
        }
        .sheet(item: $activeDetail) { target in
            LibraryCollectionDetailSheet(target: target)
                .environmentObject(app)
        }
        .alert("New Playlist", isPresented: $showNewPlaylist) {
            TextField("Playlist name", text: $newPlaylistName)
            Button("Create") {
                app.createPlaylist(name: newPlaylistName)
                newPlaylistName = ""
            }
            Button("Cancel", role: .cancel) {}
        }
    }
}

private struct LibraryCollectionDetailSheet: View {
    @EnvironmentObject var app: AppState
    @Environment(\.dismiss) private var dismiss
    let target: LibraryDetailTarget
    @State private var playlistTracks: [Track] = []

    var body: some View {
        let accent = app.accentTheme.primaryColor
        let cardFill = app.accentTheme.cardColor
        let info = resolveInfo()
        let ambient = ambientColorForSeed(info.seed, fallback: accent)

        VStack(spacing: 14) {
            Capsule()
                .fill(Color.white.opacity(0.22))
                .frame(width: 38, height: 4)
                .padding(.top, 10)

            ZStack(alignment: .leading) {
                RoundedRectangle(cornerRadius: 22, style: .continuous)
                    .fill(cardFill)
                RadialGradient(colors: [ambient.opacity(0.28), .clear], center: .topTrailing, startRadius: 10, endRadius: 220)
                    .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
                VStack(alignment: .leading, spacing: 14) {
                    HStack(spacing: 14) {
                        TrackArtworkView(
                            urlString: info.tracks.first(where: { $0.artworkUri != nil })?.artworkUri,
                            size: 74,
                            cornerRadius: 16,
                            accent: accent,
                            seed: info.seed
                        )
                        VStack(alignment: .leading, spacing: 3) {
                            Text(info.eyebrow)
                                .font(.system(size: 10, weight: .heavy))
                                .tracking(1.1)
                                .foregroundColor(accent)
                            Text(info.title)
                                .font(.system(size: 20, weight: .bold))
                                .foregroundColor(.white)
                                .lineLimit(2)
                            Text(info.subtitle)
                                .font(.system(size: 13))
                                .foregroundColor(Color(red: 0.60, green: 0.62, blue: 0.70))
                        }
                    }

                    HStack(spacing: 10) {
                        Button {
                            if !info.tracks.isEmpty {
                                app.playQueue(info.tracks, startIndex: 0, source: info.title)
                                dismiss()
                            }
                        } label: {
                            Label("Play All", systemImage: "play.fill")
                                .font(.system(size: 13, weight: .bold))
                                .foregroundColor(Color(red: 0.04, green: 0.04, blue: 0.06))
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 10)
                                .background(accent)
                                .clipShape(Capsule())
                        }
                        .disabled(info.tracks.isEmpty)

                        Button {
                            if !info.tracks.isEmpty {
                                app.playSmartShuffled(info.tracks, source: info.title)
                                dismiss()
                            }
                        } label: {
                            Label("Smart Shuffle", systemImage: "shuffle")
                                .font(.system(size: 13, weight: .semibold))
                                .foregroundColor(.white)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 10)
                                .background(Color.white.opacity(0.08))
                                .overlay(Capsule().stroke(Color.white.opacity(0.16), lineWidth: 1))
                                .clipShape(Capsule())
                        }
                        .disabled(info.tracks.isEmpty)
                    }
                }
                .padding(16)
            }
            .overlay(RoundedRectangle(cornerRadius: 22, style: .continuous).stroke(ambient.opacity(0.45), lineWidth: 1))
            .padding(.horizontal, 16)

            ScrollView(showsIndicators: false) {
                if info.tracks.isEmpty {
                    Text("No songs in this collection yet.")
                        .foregroundColor(.gray)
                        .padding(.top, 36)
                } else {
                    LazyVStack(spacing: 2) {
                        ForEach(Array(info.tracks.enumerated()), id: \.offset) { idx, track in
                            TrackRowView(
                                track: track,
                                isActive: app.currentTrack?.id == track.id,
                                accent: accent,
                                onTap: { app.playQueue(info.tracks, startIndex: idx, source: info.title) },
                                onLike: { app.toggleLike(track.id) },
                                onPlayNext: { app.playNext(track) },
                                onAddQueue: { app.addToQueue(track) }
                            )
                        }
                    }
                    .padding(.horizontal, 12)
                    .padding(.bottom, 28)
                }
            }
        }
        .background(app.accentTheme.backgroundColor.ignoresSafeArea())
        .onAppear {
            if case .playlist(let pl) = target {
                app.loadPlaylistTracks(pl.id) { loaded in
                    playlistTracks = loaded
                }
            }
        }
    }

    private func resolveInfo() -> (eyebrow: String, title: String, subtitle: String, seed: String, tracks: [Track]) {
        switch target {
        case .album(let name, let artist, let tracks):
            return ("ALBUM", name, "\(artist) · \(tracks.count) songs", "\(artist):\(name)", tracks)
        case .artist(let name, let tracks):
            let albums = Set(tracks.map { $0.album }).count
            return ("ARTIST", name, "\(albums) album\(albums == 1 ? "" : "s") · \(tracks.count) songs", name, tracks)
        case .playlist(let pl):
            return ("PLAYLIST", pl.name, "\(playlistTracks.count) songs", pl.name, playlistTracks)
        }
    }
}

struct AudioDocumentPicker: UIViewControllerRepresentable {
    let onPicked: ([URL]) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(onPicked: onPicked) }

    func makeUIViewController(context: Context) -> UIDocumentPickerViewController {
        let picker = UIDocumentPickerViewController(forOpeningContentTypes: [UTType.audio], asCopy: false)
        picker.allowsMultipleSelection = true
        picker.delegate = context.coordinator
        return picker
    }

    func updateUIViewController(_ uiViewController: UIDocumentPickerViewController, context: Context) {}

    final class Coordinator: NSObject, UIDocumentPickerDelegate {
        let onPicked: ([URL]) -> Void
        init(onPicked: @escaping ([URL]) -> Void) { self.onPicked = onPicked }

        func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
            onPicked(urls)
        }
    }
}
