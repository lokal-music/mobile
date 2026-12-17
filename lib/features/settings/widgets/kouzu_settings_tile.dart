import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:url_launcher/url_launcher.dart';

import 'package:flick/core/theme/lokal_tokens.dart';
import 'package:flick/features/discovery/discovery_http.dart';
import 'package:flick/features/discovery/kouzu_credentials.dart';
import 'package:flick/features/discovery/kouzu_source.dart';
import 'package:flick/l10n/l10n.dart';
import 'package:flick/providers/opt_in_source_provider.dart';
import 'package:flick/services/graceful_http_client.dart';
import 'package:flick/widgets/lokal/lokal_toast.dart';
import 'package:flick/widgets/lokal/settings/lokal_settings_kit.dart';

/// Opt-in Kouzu (Muzo Data) lossless FLAC source configuration row.
class KouzuSettingsTile extends ConsumerStatefulWidget
    implements LokalSearchable {
  const KouzuSettingsTile({super.key});

  @override
  String get searchText =>
      'Kouzu Muzo Data lossless FLAC streaming API key connect';

  @override
  ConsumerState<KouzuSettingsTile> createState() => _KouzuSettingsTileState();
}

class _KouzuSettingsTileState extends ConsumerState<KouzuSettingsTile> {
  final _credentials = KouzuCredentials();
  bool _hasKey = false;
  String? _account;
  bool _loading = true;

  @override
  void initState() {
    super.initState();
    unawaited(_refreshState());
  }

  Future<void> _refreshState() async {
    try {
      final key = await _credentials.getApiKey();
      final account = await _credentials.getAccount();
      if (!mounted) return;
      setState(() {
        _hasKey = key != null && key.isNotEmpty;
        _account = account;
        _loading = false;
      });
    } catch (_) {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _setEnabled(bool enabled) async {
    if (enabled && !_hasKey) {
      await _openConfigSheet();
      return;
    }
    try {
      await ref.read(kouzuEnabledProvider.notifier).set(enabled);
    } catch (_) {
      if (mounted) {
        LokalToast.fromSnackBar(
          context,
          SnackBar(
            content: Text(
              lokalText('Could not save source settings. Try again.'),
            ),
          ),
        );
      }
    }
  }

  Future<void> _openConfigSheet() async {
    await showLokalSettingsSheet<void>(
      context: context,
      isScrollControlled: true,
      builder: (ctx) => _KouzuConfigSheet(
        credentials: _credentials,
        hasKey: _hasKey,
        account: _account,
        onSaved: (enabled) async {
          await ref.read(kouzuEnabledProvider.notifier).set(enabled);
          await _refreshState();
        },
      ),
    );
    await _refreshState();
  }

  @override
  Widget build(BuildContext context) {
    final enabled = ref.watch(kouzuEnabledProvider) && _hasKey;
    final subtitle = _loading
        ? lokalText('Search and stream lossless FLAC from Kouzu (Muzo Data).')
        : _hasKey
        ? (_account != null && _account!.isNotEmpty
              ? lokalText(
                  'Connected as {account} · Tap to manage key or quota.',
                  args: {'account': _account!},
                )
              : lokalText(
                  'API key saved · Tap to manage Kouzu key or quota.',
                ))
        : lokalText(
            'Stream untouched lossless FLAC via Kouzu (data.kouzu.in). Requires a free API key.',
          );

    return LokalSettingRow(
      key: const ValueKey('kouzu-source-row'),
      label: 'Kouzu (Muzo Data)',
      description: subtitle,
      onTap: _openConfigSheet,
      trailing: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          if (!_hasKey)
            LokalSettingButton(
              label: lokalText('Connect'),
              onPressed: _openConfigSheet,
            )
          else
            Switch(
              key: const ValueKey('kouzu-source-toggle'),
              value: enabled,
              onChanged: (value) => unawaited(_setEnabled(value)),
            ),
        ],
      ),
    );
  }
}

class _KouzuConfigSheet extends StatefulWidget {
  const _KouzuConfigSheet({
    required this.credentials,
    required this.hasKey,
    required this.account,
    required this.onSaved,
  });

  final KouzuCredentials credentials;
  final bool hasKey;
  final String? account;
  final Future<void> Function(bool enabled) onSaved;

  @override
  State<_KouzuConfigSheet> createState() => _KouzuConfigSheetState();
}

class _KouzuConfigSheetState extends State<_KouzuConfigSheet> {
  final _controller = TextEditingController();
  bool _busy = false;
  bool _connecting = false;
  String? _error;
  KouzuUsage? _usage;

  @override
  void initState() {
    super.initState();
    if (widget.hasKey) {
      unawaited(_checkExistingQuota());
    }
  }

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  Future<void> _checkExistingQuota() async {
    final key = await widget.credentials.getApiKey();
    if (key == null || key.isEmpty) return;
    final client = GracefulHttpClient();
    try {
      final usage = await KouzuSource.checkApiKey(DiscoveryHttp(client), key);
      if (mounted && usage.ok) {
        setState(() => _usage = usage);
      }
    } finally {
      client.close();
    }
  }

  Future<void> _connectWithBrowser() async {
    if (_busy || _connecting) return;
    setState(() {
      _connecting = true;
      _error = null;
    });
    final client = GracefulHttpClient();
    try {
      final result = await KouzuSource.connectWithOAuth(
        http: DiscoveryHttp(client),
        launchUrl: (uri) => launchUrl(uri, mode: LaunchMode.externalApplication),
      );
      await widget.credentials.setApiKey(result.apiKey);
      if (result.account != null && result.account!.isNotEmpty) {
        await widget.credentials.setAccount(result.account!);
      }
      await widget.onSaved(true);
      if (mounted) {
        Navigator.pop(context);
        LokalToast.fromSnackBar(
          context,
          SnackBar(content: Text(lokalText('Connected to Kouzu.'))),
        );
      }
    } catch (error) {
      if (mounted) {
        setState(() => _error = error.toString());
      }
    } finally {
      client.close();
      if (mounted) setState(() => _connecting = false);
    }
  }

  Future<void> _saveManualKey() async {
    final key = KouzuSource.normalizeApiKey(_controller.text);
    if (key.isEmpty || _busy) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    final client = GracefulHttpClient();
    try {
      final check = await KouzuSource.checkApiKey(DiscoveryHttp(client), key);
      if (!check.ok) {
        if (mounted) {
          setState(
            () => _error = check.error ?? lokalText('Kouzu rejected that key.'),
          );
        }
        return;
      }
      await widget.credentials.setApiKey(key);
      await widget.onSaved(true);
      if (mounted) {
        Navigator.pop(context);
        LokalToast.fromSnackBar(
          context,
          SnackBar(content: Text(lokalText('Kouzu API key saved and enabled.'))),
        );
      }
    } catch (error) {
      if (mounted) setState(() => _error = error.toString());
    } finally {
      client.close();
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _disconnect() async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      await widget.credentials.clearAll();
      await widget.onSaved(false);
      if (mounted) Navigator.pop(context);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final t = context.lokal;
    return LokalSheetBody(
      title: 'Kouzu (Muzo Data)',
      message: lokalText(
        'Untouched lossless FLAC streaming resolved from video IDs. Search uses zero Kouzu credits; free accounts include daily lookups and unlimited FLAC streaming.',
      ),
      children: [
        if (widget.hasKey) ...[
          LokalSettingsCard(
            color: t.surface2,
            child: LokalSettingRow(
              label: widget.account ?? lokalText('Kouzu API key saved'),
              description: _usage?.remainingToday != null &&
                      _usage?.dailyLimit != null
                  ? lokalText(
                      'Daily credits: {remaining}/{limit} · FLAC streaming: unlimited',
                      args: {
                        'remaining': '${_usage!.remainingToday}',
                        'limit': '${_usage!.dailyLimit}',
                      },
                    )
                  : lokalText('FLAC streaming: unlimited'),
              trailing: const LokalStatusPill(label: 'Connected', active: true),
            ),
          ),
          const SizedBox(height: 14),
        ],
        LokalSettingsActionButton(
          label: _connecting
              ? lokalText('Waiting for browser sign-in…')
              : widget.hasKey
              ? lokalText('Reconnect with Kouzu')
              : lokalText('Connect to Kouzu'),
          icon: Icons.login_rounded,
          primary: true,
          expand: true,
          onPressed: _connecting || _busy ? null : _connectWithBrowser,
        ),
        const SizedBox(height: 14),
        TextField(
          controller: _controller,
          obscureText: true,
          autocorrect: false,
          enableSuggestions: false,
          decoration: InputDecoration(
            labelText: lokalText('API key (muzo_live_…)'),
            hintText: lokalText('Or paste your Kouzu API key manually'),
            border: const OutlineInputBorder(),
          ),
        ),
        const SizedBox(height: 10),
        LokalSettingsActionButton(
          label: _busy ? lokalText('Verifying…') : lokalText('Save API key'),
          icon: Icons.key_rounded,
          primary: false,
          expand: true,
          onPressed: _busy || _connecting ? null : _saveManualKey,
        ),
        const SizedBox(height: 10),
        LokalSettingsActionButton(
          label: 'data.kouzu.in',
          icon: Icons.open_in_new_rounded,
          primary: false,
          expand: true,
          onPressed: () => unawaited(
            launchUrl(
              Uri.https('data.kouzu.in', '/'),
              mode: LaunchMode.externalApplication,
            ),
          ),
        ),
        if (widget.hasKey) ...[
          const SizedBox(height: 10),
          LokalSettingsActionButton(
            label: lokalText('Disconnect'),
            icon: Icons.logout_rounded,
            destructive: true,
            expand: true,
            onPressed: _busy ? null : _disconnect,
          ),
        ],
        if (_error != null) ...[
          const SizedBox(height: 12),
          Text(
            _error!,
            style: TextStyle(color: Theme.of(context).colorScheme.error),
          ),
        ],
      ],
    );
  }
}
