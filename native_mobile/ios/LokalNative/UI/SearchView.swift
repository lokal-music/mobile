import SwiftUI

struct SearchView: View {
    @EnvironmentObject var app: AppState
    var onOpenSettings: () -> Void = {}

    private enum Scope: String, CaseIterable, Identifiable {
        case all = "All"
        case tracks = "Tracks"
        case albums = "Albums"
        case artists = "Artists"
        var id: String { rawValue }
    }

    @State private var scope: Scope = .all

    var body: some View {
        let accent = app.accentTheme.primaryColor
        let cardFill = app.accentTheme.cardColor
        let q = app.searchQuery.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()

        let matchedTracks = q.isEmpty ? Array(app.tracks.prefix(12)) : app.filteredTracks
        let matchedAlbums = app.albumsForCoverFlow.filter {
            q.isEmpty || $0.album.lowercased().contains(q) || $0.artist.lowercased().contains(q)
        }
        let artistGroups = Dictionary(grouping: app.tracks) { $0.artist.isEmpty ? "Unknown Artist" : $0.artist }
        let matchedArtists = artistGroups.keys.sorted().filter {
            q.isEmpty || $0.lowercased().contains(q)
        }.prefix(16)

        ScrollView(showsIndicators: false) {
            VStack(alignment: .leading, spacing: 16) {
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Unified Local Index")
                            .font(.system(size: 12))
                            .foregroundColor(Color(red: 0.60, green: 0.62, blue: 0.70))
                        Text("Search")
                            .font(.system(size: 30, weight: .bold))
                            .foregroundColor(.white)
                    }
                    Spacer()
                    Button(action: onOpenSettings) {
                        Image(systemName: "gearshape.fill")
                            .font(.system(size: 18))
                            .foregroundColor(Color(red: 0.65, green: 0.67, blue: 0.75))
                            .frame(width: 38, height: 38)
                            .background(cardFill)
                            .clipShape(Circle())
                    }
                    .buttonStyle(.plain)
                }

                // Search bar
                HStack(spacing: 10) {
                    Image(systemName: "magnifyingglass")
                        .foregroundColor(.gray)
                    TextField("Search tracks, artists, albums…", text: Binding(
                        get: { app.searchQuery },
                        set: { app.updateSearch($0) }
                    ))
                    .foregroundColor(.white)
                    .autocorrectionDisabled()
                    if !app.searchQuery.isEmpty {
                        Button {
                            app.updateSearch("")
                        } label: {
                            Image(systemName: "xmark.circle.fill")
                                .foregroundColor(.gray)
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 12)
                .obsidianCard(cornerRadius: 16, fill: cardFill)

                // Scope pills
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(Scope.allCases) { tab in
                            let active = scope == tab
                            Button {
                                scope = tab
                            } label: {
                                Text(tab.rawValue)
                                    .font(.system(size: 13, weight: .semibold))
                                    .foregroundColor(active ? Color(red: 0.04, green: 0.04, blue: 0.06) : Color(red: 0.68, green: 0.70, blue: 0.78))
                                    .padding(.horizontal, 14)
                                    .padding(.vertical, 8)
                                    .background(active ? accent : cardFill)
                                    .clipShape(Capsule())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }

                // Honest status note for Morneye add-ons on iOS
                if !q.isEmpty {
                    HStack(spacing: 8) {
                        Image(systemName: "info.circle")
                            .font(.system(size: 12))
                            .foregroundColor(.gray)
                        Text("Searching local Rust SQLite library. Online Morneye add-ons are currently Android-only.")
                            .font(.system(size: 11))
                            .foregroundColor(.gray)
                    }
                    .padding(.horizontal, 4)
                }

                if scope == .all || scope == .tracks {
                    Text("Local Tracks (\(matchedTracks.count))")
                        .font(.system(size: 18, weight: .bold))
                        .foregroundColor(.white)

                    if matchedTracks.isEmpty {
                        Text(q.isEmpty ? "Import audio files to search your local library." : "No local matches for “\(app.searchQuery)”.")
                            .font(.system(size: 13))
                            .foregroundColor(.gray)
                    } else {
                        LazyVStack(spacing: 4) {
                            ForEach(Array(matchedTracks.enumerated()), id: \.element.id) { idx, track in
                                TrackRowView(
                                    track: track,
                                    isActive: app.currentTrack?.id == track.id,
                                    accent: accent,
                                    onTap: { app.playQueue(matchedTracks, startIndex: idx, source: "Search") },
                                    onLike: { app.toggleLike(track.id) },
                                    onPlayNext: { app.playNext(track) },
                                    onAddQueue: { app.addToQueue(track) }
                                )
                            }
                        }
                    }
                }

                if (scope == .all || scope == .albums) && !matchedAlbums.isEmpty {
                    Text("Albums (\(matchedAlbums.count))")
                        .font(.system(size: 18, weight: .bold))
                        .foregroundColor(.white)

                    LazyVStack(spacing: 8) {
                        ForEach(matchedAlbums.prefix(16)) { album in
                            HStack(spacing: 12) {
                                TrackArtworkView(
                                    urlString: album.artworkUri,
                                    size: 48,
                                    cornerRadius: 10,
                                    accent: accent,
                                    seed: album.key
                                )
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(album.album)
                                        .font(.system(size: 15, weight: .semibold))
                                        .foregroundColor(.white)
                                        .lineLimit(1)
                                    Text("\(album.artist) · \(album.tracks.count) tracks")
                                        .font(.system(size: 12))
                                        .foregroundColor(.gray)
                                        .lineLimit(1)
                                }
                                Spacer()
                                Image(systemName: "play.fill")
                                    .font(.system(size: 14))
                                    .foregroundColor(accent)
                            }
                            .padding(10)
                            .obsidianCard(cornerRadius: 16, fill: cardFill)
                            .onTapGesture {
                                app.playQueue(album.tracks, startIndex: 0, source: album.album)
                            }
                        }
                    }
                }

                if (scope == .all || scope == .artists) && !matchedArtists.isEmpty {
                    Text("Artists (\(matchedArtists.count))")
                        .font(.system(size: 18, weight: .bold))
                        .foregroundColor(.white)

                    LazyVStack(spacing: 8) {
                        ForEach(Array(matchedArtists), id: \.self) { artistName in
                            let list = artistGroups[artistName] ?? []
                            HStack(spacing: 12) {
                                TrackArtworkView(
                                    urlString: list.first?.artworkUri,
                                    size: 44,
                                    cornerRadius: 22,
                                    accent: accent,
                                    seed: artistName
                                )
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(artistName)
                                        .font(.system(size: 15, weight: .semibold))
                                        .foregroundColor(.white)
                                        .lineLimit(1)
                                    Text("\(list.count) local tracks")
                                        .font(.system(size: 12))
                                        .foregroundColor(.gray)
                                }
                                Spacer()
                                Image(systemName: "play.fill")
                                    .font(.system(size: 14))
                                    .foregroundColor(accent)
                            }
                            .padding(10)
                            .obsidianCard(cornerRadius: 16, fill: cardFill)
                            .onTapGesture {
                                app.playQueue(list, startIndex: 0, source: artistName)
                            }
                        }
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, 12)
            .padding(.bottom, 165)
        }
        .background(app.accentTheme.backgroundColor.ignoresSafeArea())
    }
}
