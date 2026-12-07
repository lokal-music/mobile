import 'dart:async';

import 'package:flick/core/theme/lokal_theme.dart';
import 'package:flick/core/theme/lokal_tokens.dart';
import 'package:flick/features/discovery/discovery_artwork.dart';
import 'package:flick/features/konnekted/konnekted_data.dart';
import 'package:flick/features/konnekted/konnekted_discovery.dart';
import 'package:flick/features/konnekted/konnekted_releases.dart';
import 'package:flick/features/konnekted/library/artist_follow_store.dart';
import 'package:flick/features/konnekted/library/lokal_library_kit.dart'
    show pushLokal;
import 'package:flick/features/konnekted/library/lokal_music_detail_page.dart';
import 'package:flick/features/spotify/spotify_api.dart';
import 'package:flick/features/spotify/spotify_oauth.dart';
import 'package:flick/features/spotify/spotify_storage.dart';
import 'package:flick/features/spotify/spotify_web_api.dart';
import 'package:flick/l10n/l10n.dart';
import 'package:flick/models/song.dart';
import 'package:flick/widgets/lokal/lokal_glass.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

enum _ReleaseFilter { all, album, ep, single }

/// Discovery → Releases: newest dated releases by your followed artists.
class KonnektedReleasesView extends ConsumerStatefulWidget {
  const KonnektedReleasesView({super.key, this.followStore});

  /// Injectable in tests; defaults to [ArtistFollowStore.instance].
  final ArtistFollowStore? followStore;

  @override
  ConsumerState<KonnektedReleasesView> createState() =>
      _KonnektedReleasesViewState();
}

class _KonnektedReleasesViewState extends ConsumerState<KonnektedReleasesView> {
  _ReleaseFilter _filter = _ReleaseFilter.all;

  ArtistFollowStore get _follows =>
      widget.followStore ?? ArtistFollowStore.instance;

  @override
  void initState() {
    super.initState();
    _follows.addListener(_onFollowsChanged);
    unawaited(_follows.load());
    Future.microtask(() {
      if (mounted) ref.read(konnektedReleasesProvider.notifier).loadSaved();
    });
  }

  @override
  void didUpdateWidget(covariant KonnektedReleasesView oldWidget) {
    super.didUpdateWidget(oldWidget);
    final oldStore = oldWidget.followStore ?? ArtistFollowStore.instance;
    if (oldStore != _follows) {
      oldStore.removeListener(_onFollowsChanged);
      _follows.addListener(_onFollowsChanged);
      unawaited(_follows.load());
    }
  }

  @override
  void dispose() {
    _follows.removeListener(_onFollowsChanged);
    super.dispose();
  }

  void _onFollowsChanged() {
    if (mounted) setState(() {});
  }

  KonnektedLibraryIndex _library() => KonnektedLibraryIndex.of(
    ref.read(konnektedLibraryProvider).value ?? const [],
  );

  List<String> _libraryArtistNames(List<Song> songs) {
    final byKey = <String, String>{};
    for (final song in songs) {
      final name = song.artist.trim();
      final key = ArtistFollowStore.keyOf(name);
      if (key.isEmpty || key == 'unknown artist') continue;
      byKey.putIfAbsent(key, () => name);
    }
    return byKey.values.toList();
  }

  void _openAlbum(LokalArtistRelease release) {
    pushLokal(
      context,
      LokalMusicDetailPage.album(
        title: release.title,
        artist: release.artist,
        localSongs: _library().album(release.title, release.artist),
        initialOnline: true,
        release: release.toCatalogueAlbum(),
      ),
    );
  }

  void _openArtist(LokalArtistRelease release) {
    final artistName = release.effectiveSeedArtist;
    pushLokal(
      context,
      LokalMusicDetailPage.artist(
        name: artistName,
        localSongs: _library().artist(artistName),
        initialOnline: true,
      ),
    );
  }

  Future<void> _showReleaseMenu(LokalArtistRelease release) async {
    HapticFeedback.mediumImpact();
    final t = context.lokal;
    await showModalBottomSheet<void>(
      context: context,
      showDragHandle: true,
      builder: (sheetContext) => SafeArea(
        top: false,
        child: Padding(
          padding: const EdgeInsets.fromLTRB(12, 0, 12, 12),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              ListTile(
                leading: ClipRRect(
                  borderRadius: BorderRadius.circular(8),
                  child: SizedBox.square(
                    dimension: 44,
                    child: DiscoveryArtwork(
                      kind: DiscoveryArtworkKind.album,
                      title: release.title,
                      artist: release.artist,
                      url: release.artworkUrl,
                      width: 44,
                      height: 44,
                      placeholder: Container(
                        color: t.surface3,
                        alignment: Alignment.center,
                        child: Icon(
                          Icons.album_rounded,
                          color: t.muted,
                          size: 20,
                        ),
                      ),
                    ),
                  ),
                ),
                title: Text(
                  release.title,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(fontWeight: FontWeight.w600),
                ),
                subtitle: Text(
                  '${release.artist} · ${release.typeLabel}${release.dateLabel().isEmpty ? '' : ' · ${release.dateLabel()}'}',
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                ),
              ),
              const Divider(height: 8),
              ListTile(
                leading: const Icon(Icons.album_rounded),
                title: Text(lokalText('Open album')),
                onTap: () {
                  Navigator.of(sheetContext).pop();
                  _openAlbum(release);
                },
              ),
              ListTile(
                leading: const Icon(Icons.person_rounded),
                title: Text(lokalText('Go to artist')),
                onTap: () {
                  Navigator.of(sheetContext).pop();
                  _openArtist(release);
                },
              ),
              ListTile(
                leading: const Icon(Icons.person_remove_rounded),
                title: Text(
                  lokalText(
                    'Unfollow {artist}',
                    args: {'artist': release.effectiveSeedArtist},
                  ),
                ),
                onTap: () {
                  Navigator.of(sheetContext).pop();
                  unawaited(
                    _follows.setFollowed(release.effectiveSeedArtist, false),
                  );
                },
              ),
            ],
          ),
        ),
      ),
    );
  }

  Future<void> _openFollowedArtistsSheet(List<Song> songs) async {
    HapticFeedback.selectionClick();
    await showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      showDragHandle: true,
      builder: (_) => _FollowedArtistsSheet(
        follows: _follows,
        libraryArtists: _libraryArtistNames(songs),
      ),
    );
  }

  String _statusLine(
    KonnektedReleasesState state,
    int visibleCount,
    int followedCount,
    int newCount,
  ) {
    if (state.checking case final progress?) {
      final added = progress.added > 0
          ? ' · ${lokalText('{count} added', args: {'count': progress.added})}'
          : '';
      return lokalText(
        'Checking releases: {done}/{total} artists{added}',
        args: {'done': progress.done, 'total': progress.total, 'added': added},
      );
    }
    if (state.checkedAt != null) {
      final details = <String>[
        if (state.added > 0)
          lokalText('{count} added', args: {'count': state.added}),
        if (newCount > 0) lokalText('{count} new', args: {'count': newCount}),
        if (state.failures > 0)
          lokalText(
            '{count} artists could not be checked',
            args: {'count': state.failures},
          ),
      ];
      final suffix = details.isEmpty ? '' : ' · ${details.join(' · ')}';
      return lokalText(
        'Latest {count} releases by {artists} followed artists · checked {age}{details}',
        args: {
          'count': visibleCount,
          'artists': followedCount,
          'age': formatReleaseCheckAge(state.checkedAt),
          'details': suffix,
        },
      );
    }
    return lokalText(
      'The latest {count} releases by the artists you follow, newest first.',
      args: {'count': kReleaseLimit},
    );
  }

  @override
  Widget build(BuildContext context) {
    final t = context.lokal;
    final state = ref.watch(konnektedReleasesProvider);
    final songs = ref.watch(konnektedLibraryProvider).value ?? const <Song>[];
    final followedNames = _follows.followedNames;

    // Unfollowing an artist removes their releases immediately without re-checking.
    final visibleItems = [
      for (final release in state.items)
        if (_follows.isFollowed(release.effectiveSeedArtist)) release,
    ];
    final newCount = visibleItems.where((r) => r.isNew()).length;
    final filteredItems = switch (_filter) {
      _ReleaseFilter.all => visibleItems,
      _ReleaseFilter.album =>
        visibleItems.where((r) => r.releaseType == 'album').toList(),
      _ReleaseFilter.ep =>
        visibleItems.where((r) => r.releaseType == 'ep').toList(),
      _ReleaseFilter.single =>
        visibleItems.where((r) => r.releaseType == 'single').toList(),
    };

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(20, 18, 20, 12),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                lokalText('RELEASES'),
                style: LokalTheme.label(t, size: 11, color: t.accent),
              ),
              const SizedBox(height: 4),
              Text(
                lokalText('New from your artists'),
                style: TextStyle(
                  fontSize: 20,
                  fontWeight: FontWeight.w600,
                  color: t.text,
                  letterSpacing: -0.2,
                ),
              ),
              const SizedBox(height: 4),
              Text(
                _statusLine(
                  state,
                  visibleItems.length,
                  followedNames.length,
                  newCount,
                ),
                style: TextStyle(fontSize: 12, color: t.muted, height: 1.35),
              ),
              const SizedBox(height: 12),
              Wrap(
                spacing: 8,
                runSpacing: 8,
                crossAxisAlignment: WrapCrossAlignment.center,
                children: [
                  _ActionPill(
                    icon: Icons.people_outline_rounded,
                    label: lokalText('Followed artists'),
                    badge: '${followedNames.length}',
                    onTap: () => unawaited(_openFollowedArtistsSheet(songs)),
                  ),
                  if (state.isChecking)
                    _ActionPill(
                      loading: true,
                      label: lokalText('Stop'),
                      trailingIcon: Icons.close_rounded,
                      onTap: () {
                        HapticFeedback.selectionClick();
                        unawaited(
                          ref.read(konnektedReleasesProvider.notifier).stop(),
                        );
                      },
                    )
                  else if (followedNames.isNotEmpty && state.checkedAt == null)
                    _ActionPill(
                      accent: true,
                      icon: Icons.auto_awesome_rounded,
                      label: lokalText('Check for releases'),
                      onTap: () {
                        HapticFeedback.selectionClick();
                        unawaited(
                          ref
                              .read(konnektedReleasesProvider.notifier)
                              .check(followedNames),
                        );
                      },
                    ),
                ],
              ),
              if (state.checking case final progress?) ...[
                const SizedBox(height: 12),
                ClipRRect(
                  borderRadius: BorderRadius.circular(999),
                  child: LinearProgressIndicator(
                    value: progress.total > 0 ? progress.fraction : null,
                    minHeight: 3,
                    backgroundColor: t.surface3,
                    color: t.accent,
                  ),
                ),
              ],
            ],
          ),
        ),
        if (visibleItems.isNotEmpty) ...[
          Padding(
            padding: const EdgeInsets.fromLTRB(20, 0, 20, 10),
            child: SingleChildScrollView(
              scrollDirection: Axis.horizontal,
              child: Row(
                children: [
                  for (final filter in _ReleaseFilter.values) ...[
                    _FilterChip(
                      label: switch (filter) {
                        _ReleaseFilter.all => lokalText('All'),
                        _ReleaseFilter.album => lokalText('Albums'),
                        _ReleaseFilter.ep => lokalText('EPs'),
                        _ReleaseFilter.single => lokalText('Singles'),
                      },
                      selected: _filter == filter,
                      onTap: () {
                        if (_filter == filter) return;
                        HapticFeedback.selectionClick();
                        setState(() => _filter = filter);
                      },
                    ),
                    if (filter != _ReleaseFilter.values.last)
                      const SizedBox(width: 8),
                  ],
                ],
              ),
            ),
          ),
          if (filteredItems.isEmpty)
            Padding(
              padding: const EdgeInsets.fromLTRB(20, 12, 20, 20),
              child: _EmptyCard(
                icon: Icons.filter_list_off_rounded,
                title: lokalText('No matching releases'),
                subtitle: lokalText(
                  'Try switching back to All to see every release.',
                ),
                actionLabel: lokalText('Show all'),
                onAction: () => setState(() => _filter = _ReleaseFilter.all),
              ),
            )
          else
            Column(
              children: [
                for (var i = 0; i < filteredItems.length; i++)
                  _ReleaseRow(
                    release: filteredItems[i],
                    index: i,
                    onOpen: () => _openAlbum(filteredItems[i]),
                    onMore: () => unawaited(_showReleaseMenu(filteredItems[i])),
                  ),
              ],
            ),
        ] else if (!state.isChecking)
          Padding(
            padding: const EdgeInsets.fromLTRB(20, 8, 20, 20),
            child: followedNames.isEmpty
                ? _EmptyCard(
                    icon: Icons.calendar_today_rounded,
                    title: lokalText(
                      'Follow artists to see their new releases here.',
                    ),
                    subtitle: lokalText(
                      'Choose library artists or import your followed artists from Spotify.',
                    ),
                    actionLabel: lokalText('Choose artists to follow'),
                    actionIcon: Icons.people_outline_rounded,
                    onAction: () =>
                        unawaited(_openFollowedArtistsSheet(songs)),
                  )
                : _EmptyCard(
                    icon: Icons.calendar_today_rounded,
                    title: state.checkedAt != null
                        ? lokalText('No dated releases were found.')
                        : lokalText('See what your artists released lately.'),
                    subtitle: state.checkedAt != null
                        ? lokalText('Pull down to check again.')
                        : lokalText(
                            'Pull down or tap below to check each followed artist’s catalogue.',
                          ),
                    actionLabel: state.checkedAt == null
                        ? lokalText('Check for releases')
                        : null,
                    actionIcon: Icons.refresh_rounded,
                    onAction: state.checkedAt == null
                        ? () {
                            HapticFeedback.selectionClick();
                            unawaited(
                              ref
                                  .read(konnektedReleasesProvider.notifier)
                                  .check(followedNames),
                            );
                          }
                        : null,
                  ),
          ),
      ],
    );
  }
}

class _ActionPill extends StatelessWidget {
  const _ActionPill({
    required this.label,
    required this.onTap,
    this.icon,
    this.trailingIcon,
    this.badge,
    this.accent = false,
    this.loading = false,
  });

  final String label;
  final VoidCallback onTap;
  final IconData? icon;
  final IconData? trailingIcon;
  final String? badge;
  final bool accent;
  final bool loading;

  @override
  Widget build(BuildContext context) {
    final t = context.lokal;
    final foreground = accent ? t.onAccent : t.text;
    final content = Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        if (loading)
          SizedBox(
            width: 13,
            height: 13,
            child: CircularProgressIndicator(
              strokeWidth: 1.8,
              color: t.accent,
            ),
          )
        else if (icon != null)
          Icon(icon, size: 15, color: foreground),
        if (loading || icon != null) const SizedBox(width: 7),
        Text(
          label,
          style: TextStyle(
            fontSize: 12,
            fontWeight: FontWeight.w600,
            color: foreground,
          ),
        ),
        if (badge != null) ...[
          const SizedBox(width: 6),
          Text(
            badge!,
            style: TextStyle(
              fontSize: 12,
              fontWeight: FontWeight.w600,
              color: accent ? t.onAccent.withValues(alpha: .8) : t.muted,
              fontFeatures: const [FontFeature.tabularFigures()],
            ),
          ),
        ],
        if (trailingIcon != null) ...[
          const SizedBox(width: 6),
          Icon(trailingIcon, size: 14, color: t.muted),
        ],
      ],
    );

    if (accent) {
      return Material(
        color: t.accent,
        borderRadius: BorderRadius.circular(999),
        child: InkWell(
          onTap: onTap,
          borderRadius: BorderRadius.circular(999),
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 9),
            child: content,
          ),
        ),
      );
    }

    return LokalGlass.capsule(
      thickness: LokalGlassThickness.thin,
      shadow: false,
      padding: EdgeInsets.zero,
      child: Material(
        color: Colors.transparent,
        child: InkWell(
          onTap: onTap,
          borderRadius: BorderRadius.circular(999),
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 9),
            child: content,
          ),
        ),
      ),
    );
  }
}

class _FilterChip extends StatelessWidget {
  const _FilterChip({
    required this.label,
    required this.selected,
    required this.onTap,
  });

  final String label;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final t = context.lokal;
    return Material(
      color: selected ? t.accent : t.surface2,
      borderRadius: BorderRadius.circular(999),
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(999),
        child: Container(
          padding: const EdgeInsets.symmetric(horizontal: 13, vertical: 7),
          decoration: BoxDecoration(
            borderRadius: BorderRadius.circular(999),
            border: Border.all(
              color: selected ? Colors.transparent : t.border,
            ),
          ),
          child: Text(
            label,
            style: TextStyle(
              fontSize: 12,
              fontWeight: FontWeight.w600,
              color: selected ? t.onAccent : t.muted,
            ),
          ),
        ),
      ),
    );
  }
}

class _ReleaseRow extends StatelessWidget {
  const _ReleaseRow({
    required this.release,
    required this.index,
    required this.onOpen,
    required this.onMore,
  });

  final LokalArtistRelease release;
  final int index;
  final VoidCallback onOpen;
  final VoidCallback onMore;

  @override
  Widget build(BuildContext context) {
    final t = context.lokal;
    final isNew = release.isNew();
    final date = release.dateLabel();
    final placeholder = Container(
      color: t.surface3,
      alignment: Alignment.center,
      child: Icon(Icons.album_rounded, color: t.muted, size: 24),
    );

    return Semantics(
      button: true,
      label: lokalText(
        'Open {title} by {artist}',
        args: {'title': release.title, 'artist': release.artist},
      ),
      excludeSemantics: true,
      onTap: onOpen,
      onLongPress: onMore,
      child: InkWell(
        onTap: onOpen,
        onLongPress: onMore,
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 8),
          child: Row(
            children: [
              SizedBox(
                width: 24,
                child: Text(
                  '${index + 1}',
                  textAlign: TextAlign.right,
                  style: TextStyle(
                    fontSize: 12,
                    color: t.muted,
                    fontFeatures: const [FontFeature.tabularFigures()],
                  ),
                ),
              ),
              const SizedBox(width: 12),
              ClipRRect(
                borderRadius: BorderRadius.circular(10),
                child: SizedBox.square(
                  dimension: 60,
                  child: DiscoveryArtwork(
                    kind: DiscoveryArtworkKind.album,
                    title: release.title,
                    artist: release.artist,
                    url: release.artworkUrl,
                    width: 60,
                    height: 60,
                    placeholder: placeholder,
                  ),
                ),
              ),
              const SizedBox(width: 14),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Row(
                      children: [
                        Flexible(
                          child: Text(
                            release.title,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: TextStyle(
                              fontSize: 15,
                              fontWeight: FontWeight.w600,
                              color: t.text,
                            ),
                          ),
                        ),
                        if (isNew) ...[
                          const SizedBox(width: 6),
                          Container(
                            padding: const EdgeInsets.symmetric(
                              horizontal: 6,
                              vertical: 2,
                            ),
                            decoration: BoxDecoration(
                              color: t.accent.withValues(alpha: .18),
                              borderRadius: BorderRadius.circular(999),
                            ),
                            child: Text(
                              lokalText('NEW'),
                              style: TextStyle(
                                fontSize: 9,
                                fontWeight: FontWeight.w700,
                                letterSpacing: 0.8,
                                color: t.accent,
                              ),
                            ),
                          ),
                        ],
                      ],
                    ),
                    const SizedBox(height: 2),
                    Text(
                      release.artist,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: TextStyle(fontSize: 13, color: t.muted),
                    ),
                    const SizedBox(height: 5),
                    Row(
                      children: [
                        Container(
                          padding: const EdgeInsets.symmetric(
                            horizontal: 6,
                            vertical: 1.5,
                          ),
                          decoration: BoxDecoration(
                            borderRadius: BorderRadius.circular(5),
                            border: Border.all(color: t.border),
                          ),
                          child: Text(
                            release.typeLabel.toUpperCase(),
                            style: TextStyle(
                              fontSize: 9.5,
                              fontWeight: FontWeight.w600,
                              letterSpacing: 0.7,
                              color: t.muted,
                            ),
                          ),
                        ),
                        if (date.isNotEmpty) ...[
                          const SizedBox(width: 8),
                          Icon(
                            Icons.calendar_today_rounded,
                            size: 11,
                            color: t.muted,
                          ),
                          const SizedBox(width: 4),
                          Flexible(
                            child: Text(
                              date,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: TextStyle(fontSize: 11, color: t.muted),
                            ),
                          ),
                        ],
                      ],
                    ),
                  ],
                ),
              ),
              IconButton(
                tooltip: lokalText('More'),
                onPressed: onMore,
                icon: Icon(
                  Icons.more_horiz_rounded,
                  size: 20,
                  color: t.muted,
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _EmptyCard extends StatelessWidget {
  const _EmptyCard({
    required this.icon,
    required this.title,
    required this.subtitle,
    this.actionLabel,
    this.actionIcon,
    this.onAction,
  });

  final IconData icon;
  final String title;
  final String subtitle;
  final String? actionLabel;
  final IconData? actionIcon;
  final VoidCallback? onAction;

  @override
  Widget build(BuildContext context) {
    final t = context.lokal;
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 24, vertical: 32),
      decoration: BoxDecoration(
        color: t.surface2,
        borderRadius: BorderRadius.circular(18),
        border: Border.all(color: t.border),
      ),
      child: Column(
        children: [
          Icon(icon, size: 30, color: t.muted.withValues(alpha: .7)),
          const SizedBox(height: 12),
          Text(
            title,
            textAlign: TextAlign.center,
            style: TextStyle(
              fontSize: 14,
              fontWeight: FontWeight.w600,
              color: t.text,
            ),
          ),
          const SizedBox(height: 6),
          Text(
            subtitle,
            textAlign: TextAlign.center,
            style: TextStyle(fontSize: 12, color: t.muted, height: 1.4),
          ),
          if (actionLabel != null && onAction != null) ...[
            const SizedBox(height: 16),
            _ActionPill(
              accent: true,
              icon: actionIcon,
              label: actionLabel!,
              onTap: onAction!,
            ),
          ],
        ],
      ),
    );
  }
}

class _ArtistOption {
  const _ArtistOption({
    required this.key,
    required this.name,
    required this.inLibrary,
  });

  final String key;
  final String name;
  final bool inLibrary;
}

class _FollowedArtistsSheet extends StatefulWidget {
  const _FollowedArtistsSheet({
    required this.follows,
    required this.libraryArtists,
  });

  final ArtistFollowStore follows;
  final List<String> libraryArtists;

  @override
  State<_FollowedArtistsSheet> createState() => _FollowedArtistsSheetState();
}

class _FollowedArtistsSheetState extends State<_FollowedArtistsSheet> {
  final _searchController = TextEditingController();
  String _query = '';
  bool _importing = false;
  String? _importStatus;
  String? _importError;

  @override
  void initState() {
    super.initState();
    widget.follows.addListener(_onChanged);
  }

  @override
  void dispose() {
    widget.follows.removeListener(_onChanged);
    _searchController.dispose();
    super.dispose();
  }

  void _onChanged() {
    if (mounted) setState(() {});
  }

  List<_ArtistOption> _allArtists() {
    final byKey = <String, _ArtistOption>{};
    for (final name in widget.libraryArtists) {
      final key = ArtistFollowStore.keyOf(name);
      if (key.isEmpty) continue;
      byKey.putIfAbsent(
        key,
        () => _ArtistOption(key: key, name: name, inLibrary: true),
      );
    }
    for (final name in widget.follows.followedNames) {
      final key = ArtistFollowStore.keyOf(name);
      if (key.isEmpty) continue;
      byKey.putIfAbsent(
        key,
        () => _ArtistOption(key: key, name: name, inLibrary: false),
      );
    }
    final list = byKey.values.toList()
      ..sort((a, b) => a.name.toLowerCase().compareTo(b.name.toLowerCase()));
    return list;
  }

  Future<void> _setMany(List<_ArtistOption> targets, bool follow) async {
    for (final artist in targets) {
      await widget.follows.setFollowed(artist.name, follow);
    }
  }

  Future<void> _importSpotify() async {
    if (_importing) return;
    setState(() {
      _importing = true;
      _importError = null;
      _importStatus = lokalText('Connecting to Spotify…');
    });
    final settings = SpotifySettingsStore();
    final oauth = SpotifyOAuthService(tokenStore: settings.tokenStore);
    SpotifyWebApi? api;
    try {
      if (!await oauth.isConnected) await oauth.signIn();
      api = SpotifyWebApi(store: settings.tokenStore, oauth: oauth);
      final names = await api.getFollowedArtists(
        onProgress: (count) {
          if (mounted) {
            setState(
              () => _importStatus = lokalText(
                'Reading Spotify favorites… {count} artists',
                args: {'count': count},
              ),
            );
          }
        },
      );
      final imported = await widget.follows.importNames(names);
      if (!mounted) return;
      setState(() {
        _importStatus = imported.received == 0
            ? lokalText('No followed artists found on Spotify.')
            : lokalText(
                'Imported {added} new favorites ({received} found on Spotify).',
                args: {'added': imported.added, 'received': imported.received},
              );
      });
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _importStatus = null;
        _importError = error is SpotifyApiException || error is SpotifyOAuthException
            ? lokalText(error.toString())
            : lokalText(
                'Could not import Spotify artists. Check your connection and retry.',
              );
      });
    } finally {
      api?.close();
      if (mounted) setState(() => _importing = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final t = context.lokal;
    final all = _allArtists();
    final needle = _query.trim().toLowerCase();
    final shown = needle.isEmpty
        ? all
        : all.where((a) => a.name.toLowerCase().contains(needle)).toList();
    final followedCount = all
        .where((a) => widget.follows.isFollowed(a.name))
        .length;
    final allShownFollowed =
        shown.isNotEmpty &&
        shown.every((a) => widget.follows.isFollowed(a.name));

    return SafeArea(
      top: false,
      child: ConstrainedBox(
        constraints: BoxConstraints(
          maxHeight: MediaQuery.sizeOf(context).height * 0.82,
        ),
        child: Padding(
          padding: EdgeInsets.fromLTRB(
            20,
            4,
            20,
            16 + MediaQuery.viewInsetsOf(context).bottom,
          ),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Text(
                lokalText('Followed artists'),
                style: Theme.of(context).textTheme.titleLarge,
              ),
              const SizedBox(height: 6),
              Text(
                lokalText(
                  'Releases shows the new releases of the artists you follow. Tick library artists here or press Follow on their page.',
                ),
                style: TextStyle(fontSize: 12, color: t.muted, height: 1.35),
              ),
              const SizedBox(height: 12),
              TextField(
                controller: _searchController,
                onChanged: (value) => setState(() => _query = value),
                decoration: InputDecoration(
                  isDense: true,
                  hintText: lokalText('Search artists'),
                  prefixIcon: const Icon(Icons.search_rounded, size: 18),
                  suffixIcon: _query.isEmpty
                      ? null
                      : IconButton(
                          icon: const Icon(Icons.close_rounded, size: 18),
                          onPressed: () {
                            _searchController.clear();
                            setState(() => _query = '');
                          },
                        ),
                  border: OutlineInputBorder(
                    borderRadius: BorderRadius.circular(12),
                  ),
                ),
              ),
              const SizedBox(height: 10),
              Row(
                children: [
                  Expanded(
                    child: Text(
                      lokalText(
                        '{followed} followed of {total}',
                        args: {'followed': followedCount, 'total': all.length},
                      ),
                      style: TextStyle(fontSize: 12, color: t.muted),
                    ),
                  ),
                  if (shown.isNotEmpty)
                    TextButton(
                      onPressed: () => unawaited(
                        _setMany(shown, !allShownFollowed),
                      ),
                      child: Text(
                        allShownFollowed
                            ? (needle.isNotEmpty
                                  ? lokalText('Unfollow these')
                                  : lokalText('Unfollow all'))
                            : (needle.isNotEmpty
                                  ? lokalText('Follow these')
                                  : lokalText('Follow all')),
                      ),
                    ),
                ],
              ),
              Flexible(
                child: shown.isEmpty
                    ? Padding(
                        padding: const EdgeInsets.symmetric(vertical: 28),
                        child: Text(
                          all.isNotEmpty
                              ? lokalText('No artist matches.')
                              : lokalText(
                                  'No artists yet. Add music to your library, or import the ones you follow below.',
                                ),
                          textAlign: TextAlign.center,
                          style: TextStyle(fontSize: 12, color: t.muted),
                        ),
                      )
                    : ListView.builder(
                        shrinkWrap: true,
                        itemCount: shown.length,
                        itemBuilder: (context, index) {
                          final artist = shown[index];
                          final followed = widget.follows.isFollowed(
                            artist.name,
                          );
                          return CheckboxListTile(
                            dense: true,
                            contentPadding: EdgeInsets.zero,
                            controlAffinity: ListTileControlAffinity.leading,
                            activeColor: t.accent,
                            checkColor: t.onAccent,
                            value: followed,
                            onChanged: (value) => unawaited(
                              widget.follows.setFollowed(
                                artist.name,
                                value ?? false,
                              ),
                            ),
                            title: Text(
                              artist.name,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: TextStyle(fontSize: 14, color: t.text),
                            ),
                            secondary: artist.inLibrary
                                ? null
                                : Text(
                                    lokalText('Not in library'),
                                    style: TextStyle(
                                      fontSize: 11,
                                      color: t.muted,
                                    ),
                                  ),
                          );
                        },
                      ),
              ),
              const Divider(height: 16),
              Row(
                children: [
                  Expanded(
                    child: Text(
                      lokalText('Import followed artists from Spotify'),
                      style: TextStyle(fontSize: 12, color: t.muted),
                    ),
                  ),
                  const SizedBox(width: 8),
                  FilledButton.tonalIcon(
                    onPressed: _importing ? null : () => unawaited(_importSpotify()),
                    icon: _importing
                        ? const SizedBox(
                            width: 14,
                            height: 14,
                            child: CircularProgressIndicator(strokeWidth: 2),
                          )
                        : const Icon(Icons.link_rounded, size: 16),
                    label: Text(lokalText('Import')),
                  ),
                ],
              ),
              if (_importStatus != null) ...[
                const SizedBox(height: 6),
                Text(
                  _importStatus!,
                  style: TextStyle(fontSize: 11, color: t.muted),
                ),
              ],
              if (_importError != null) ...[
                const SizedBox(height: 6),
                Text(
                  _importError!,
                  style: TextStyle(
                    fontSize: 11,
                    color: t.isLight
                        ? const Color(0xFFB91C1C)
                        : const Color(0xFFFECACA),
                  ),
                ),
              ],
            ],
          ),
        ),
      ),
    );
  }
}
