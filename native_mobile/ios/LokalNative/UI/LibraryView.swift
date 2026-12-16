import SwiftUI
import UIKit
import UniformTypeIdentifiers

struct LibraryView: View {
    @EnvironmentObject var app: AppState
    @State private var selectedTab = 0
    @State private var showImporter = false
    @State private var showNewPlaylist = false
    @State private var newPlaylistName = ""

    private var groupedAlbums: [(String, [Track])] {
        Dictionary(grouping: app.filteredTracks, by: { $0.album })
            .sorted { $0.key.localizedCaseInsensitiveCompare($1.key) == .orderedAscending }
    }

    private var groupedArtists: [(String, [Track])] {
        Dictionary(grouping: app.filteredTracks, by: { $0.artist })
            .sorted { $0.key.localizedCaseInsensitiveCompare($1.key) == .orderedAscending }
    }

    var body: some View {
        let accent = app.accentTheme.primaryColor
        VStack(spacing: 12) {
            HStack {
                Text("Library")
                    .font(.system(size: 28, weight: .bold))
                    .foregroundColor(.white)
                Spacer()
                Button {
                    showImporter = true
                } label: {
                    Label("Import", systemImage: "plus")
                        .font(.system(size: 13, weight: .bold))
                        .foregroundColor(.black)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 7)
                        .background(accent)
                        .cornerRadius(12)
                }
                Button {
                    app.scanDocumentsLibrary()
                } label: {
                    Image(systemName: "arrow.clockwise")
                        .foregroundColor(accent)
                        .padding(8)
                        .obsidianGlass(cornerRadius: 12)
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, 12)

            // Instant Rust Search Bar
            HStack {
                Image(systemName: "magnifyingglass").foregroundColor(accent)
                TextField("Instant Rust search…", text: Binding(
                    get: { app.searchQuery },
                    set: { app.updateSearch($0) }
                ))
                .foregroundColor(.white)
                .autocorrectionDisabled()
                if !app.searchQuery.isEmpty {
                    Button { app.updateSearch("") } label: {
                        Image(systemName: "xmark.circle.fill").foregroundColor(.gray)
                    }
                }
            }
            .padding(12)
            .obsidianGlass(cornerRadius: 14)
            .padding(.horizontal, 16)

            Picker("Library Tab", selection: $selectedTab) {
                Text("Tracks").tag(0)
                Text("Albums").tag(1)
                Text("Artists").tag(2)
                Text("Playlists").tag(3)
            }
            .pickerStyle(.segmented)
            .padding(.horizontal, 16)

            ScrollView {
                LazyVStack(spacing: 8) {
                    if selectedTab == 0 {
                        ForEach(Array(app.filteredTracks.enumerated()), id: \.element.id) { idx, track in
                            TrackRowView(
                                track: track,
                                isActive: app.currentTrack?.id == track.id,
                                accent: accent,
                                onTap: { app.playQueue(app.filteredTracks, startIndex: idx) },
                                onLike: { app.toggleLike(track.id) },
                                onPlayNext: { app.playNext(track) },
                                onAddQueue: { app.addToQueue(track) }
                            )
                        }
                    } else if selectedTab == 1 {
                        ForEach(groupedAlbums, id: \.0) { album, tracks in
                            HStack(spacing: 12) {
                                TrackArtworkView(urlString: tracks.first?.artworkUri, size: 52, cornerRadius: 10, accent: accent)
                                VStack(alignment: .leading) {
                                    Text(album).font(.system(size: 15, weight: .semibold)).foregroundColor(.white)
                                    Text("\(tracks.first?.artist ?? "") • \(tracks.count) tracks").font(.system(size: 12)).foregroundColor(.gray)
                                }
                                Spacer()
                            }
                            .padding(12)
                            .obsidianGlass(cornerRadius: 16)
                            .onTapGesture { app.playQueue(tracks, startIndex: 0) }
                        }
                    } else if selectedTab == 2 {
                        ForEach(groupedArtists, id: \.0) { artist, tracks in
                            HStack {
                                VStack(alignment: .leading) {
                                    Text(artist).font(.system(size: 15, weight: .semibold)).foregroundColor(.white)
                                    Text("\(tracks.count) tracks").font(.system(size: 12)).foregroundColor(.gray)
                                }
                                Spacer()
                                Text("PLAY").font(.system(size: 11, weight: .bold)).foregroundColor(accent)
                            }
                            .padding(14)
                            .obsidianGlass(cornerRadius: 16)
                            .onTapGesture { app.playQueue(tracks, startIndex: 0) }
                        }
                    } else {
                        Button {
                            showNewPlaylist = true
                        } label: {
                            Label("New Playlist", systemImage: "plus.circle.fill")
                                .font(.system(size: 14, weight: .bold))
                                .foregroundColor(.black)
                                .frame(maxWidth: .infinity)
                                .padding(12)
                                .background(accent)
                                .cornerRadius(14)
                        }
                        ForEach(app.playlists) { pl in
                            HStack {
                                Image(systemName: "music.note.list").foregroundColor(accent)
                                VStack(alignment: .leading) {
                                    Text(pl.name).font(.system(size: 15, weight: .semibold)).foregroundColor(.white)
                                    Text("\(pl.trackCount) tracks").font(.system(size: 12)).foregroundColor(.gray)
                                }
                                Spacer()
                            }
                            .padding(14)
                            .obsidianGlass(cornerRadius: 16)
                            .onTapGesture { app.playPlaylist(pl.id) }
                        }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 130)
            }
        }
        .background(app.accentTheme.backgroundColor.ignoresSafeArea())
        .sheet(isPresented: $showImporter) {
            AudioDocumentPicker { urls in app.importAudioFiles(urls) }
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
