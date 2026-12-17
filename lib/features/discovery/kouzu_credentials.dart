import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:flick/services/playback_secure_storage.dart';

/// Securely stores the listener's personal Kouzu (Muzo Data) API key and
/// optional display account identifier. Keys are never written to plain
/// preferences or diagnostics logs.
class KouzuCredentials {
  KouzuCredentials({FlutterSecureStorage? storage})
    : _storage = storage ?? const PlaybackSecureStorage();

  final FlutterSecureStorage _storage;

  static const _kApiKey = 'kouzu_api_key';
  static const _kAccount = 'kouzu_account';

  Future<void> setApiKey(String apiKey) async {
    await _storage.write(key: _kApiKey, value: apiKey.trim());
  }

  Future<String?> getApiKey() async {
    final value = await _storage.read(key: _kApiKey);
    final trimmed = value?.trim() ?? '';
    return trimmed.isEmpty ? null : trimmed;
  }

  Future<void> setAccount(String account) async {
    final trimmed = account.trim();
    if (trimmed.isEmpty) return;
    await _storage.write(key: _kAccount, value: trimmed);
  }

  Future<String?> getAccount() async {
    final value = await _storage.read(key: _kAccount);
    final trimmed = value?.trim() ?? '';
    return trimmed.isEmpty ? null : trimmed;
  }

  Future<void> clearAll() async {
    await _storage.delete(key: _kApiKey);
    await _storage.delete(key: _kAccount);
  }
}
