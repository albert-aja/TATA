import 'dart:convert';
import 'dart:io';
import 'dart:math';
import 'dart:typed_data';

import 'package:cryptography/cryptography.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';

import 'command.dart';
import 'command_store.dart';

class CorruptedQueueException implements Exception {
  const CorruptedQueueException(this.message);
  final String message;

  @override
  String toString() => message;
}

abstract class QueueKeyStore {
  Future<Uint8List> getOrCreateKey();
  Future<void> deleteKey();
}

/// Pure-Dart random 256-bit key holder used in unit and widget tests.
class InMemoryQueueKeyStore implements QueueKeyStore {
  Uint8List? _key;

  @override
  Future<Uint8List> getOrCreateKey() async =>
      _key ??= _randomBytes(EncryptedCommandStore.keyLengthBytes);

  @override
  Future<void> deleteKey() async {
    _key = null;
  }
}

/// Wraps the AES-256 data key in the platform keystore (Android Keystore / iOS Keychain).
class SecureQueueKeyStore implements QueueKeyStore {
  SecureQueueKeyStore({
    FlutterSecureStorage? storage,
    this.keyName = defaultKeyName,
  }) : _storage = storage ??
            const FlutterSecureStorage(
              aOptions: AndroidOptions(),
              iOptions: IOSOptions(
                accessibility: KeychainAccessibility.first_unlock_this_device,
              ),
            );

  static const String defaultKeyName = 'pms_mobile.command_queue.aes256_key';

  final FlutterSecureStorage _storage;
  final String keyName;

  @override
  Future<Uint8List> getOrCreateKey() async {
    final existing = await _storage.read(key: keyName);
    if (existing != null && existing.isNotEmpty) {
      try {
        final decoded = base64Decode(existing);
        if (decoded.length == EncryptedCommandStore.keyLengthBytes) {
          return decoded;
        }
      } catch (_) {
        // Regenerate if stored key material is malformed.
      }
    }
    final generated = _randomBytes(EncryptedCommandStore.keyLengthBytes);
    await _storage.write(key: keyName, value: base64Encode(generated));
    return generated;
  }

  @override
  Future<void> deleteKey() => _storage.delete(key: keyName);
}

Uint8List _randomBytes(int length) {
  final rng = Random.secure();
  return Uint8List.fromList(List<int>.generate(length, (_) => rng.nextInt(256)));
}

/// Encrypted offline command queue persisted atomically as an AES-256-GCM JSON envelope.
class EncryptedCommandStore extends CommandStore {
  EncryptedCommandStore(
    this._file,
    this._keyStore, {
    this.legacyPlaintextFile,
    AesGcm? algorithm,
  }) : _algorithm = algorithm ?? AesGcm.with256bits();

  static const int envelopeVersion = 1;
  static const String envelopeAlgorithm = 'AES-256-GCM';
  static const int keyLengthBytes = 32;
  static const int nonceLengthBytes = 12;

  final File _file;
  final QueueKeyStore _keyStore;
  final File? legacyPlaintextFile;
  final AesGcm _algorithm;
  Map<String, Command>? _cache;

  Future<Map<String, Command>> _load() async {
    if (_cache != null) return _cache!;
    final map = <String, Command>{};

    if (legacyPlaintextFile != null && await legacyPlaintextFile!.exists()) {
      if (!await _file.exists()) {
        final legacyText = await legacyPlaintextFile!.readAsString();
        if (legacyText.trim().isNotEmpty) {
          for (final item in jsonDecode(legacyText) as List) {
            final c = Command.fromJson(Map<String, dynamic>.from(item as Map));
            map[c.commandId] = c;
          }
        }
        _cache = map;
        if (map.isNotEmpty) {
          await _save();
        }
      }
      await _shredFile(legacyPlaintextFile!);
      if (_cache != null) return _cache!;
    }

    if (await _file.exists()) {
      final raw = await _file.readAsString();
      if (raw.trim().isNotEmpty) {
        final commands = await _decryptEnvelope(raw);
        for (final c in commands) {
          map[c.commandId] = c;
        }
      }
    }
    return _cache = map;
  }

  Future<List<Command>> _decryptEnvelope(String raw) async {
    try {
      final decoded = jsonDecode(raw);
      if (decoded is! Map) {
        throw const CorruptedQueueException('Invalid encrypted queue envelope.');
      }
      final env = Map<String, dynamic>.from(decoded);
      if (env['v'] != envelopeVersion || env['alg'] != envelopeAlgorithm) {
        throw const CorruptedQueueException('Unsupported encrypted queue envelope version.');
      }
      final nonce = base64Decode(env['nonce'] as String);
      final ct = base64Decode(env['ct'] as String);
      final macBytes = base64Decode(env['mac'] as String);
      final keyBytes = await _keyStore.getOrCreateKey();
      final box = SecretBox(ct, nonce: nonce, mac: Mac(macBytes));
      final clearBytes = await _algorithm.decrypt(box, secretKey: SecretKey(keyBytes));
      final list = jsonDecode(utf8.decode(clearBytes)) as List;
      return list
          .map((e) => Command.fromJson(Map<String, dynamic>.from(e as Map)))
          .toList();
    } on CorruptedQueueException {
      rethrow;
    } on SecretBoxAuthenticationError {
      throw const CorruptedQueueException('Offline queue authentication failed.');
    } catch (e) {
      throw CorruptedQueueException('Unable to read encrypted offline queue: $e');
    }
  }

  Future<void> _save() async {
    final keyBytes = await _keyStore.getOrCreateKey();
    final nonce = _randomBytes(nonceLengthBytes);
    final payload = jsonEncode((_cache ?? {}).values.map((c) => c.toJson()).toList());
    final box = await _algorithm.encrypt(
      utf8.encode(payload),
      secretKey: SecretKey(keyBytes),
      nonce: nonce,
    );
    final envelope = jsonEncode({
      'v': envelopeVersion,
      'alg': envelopeAlgorithm,
      'nonce': base64Encode(box.nonce),
      'ct': base64Encode(box.cipherText),
      'mac': base64Encode(box.mac.bytes),
    });
    await _file.parent.create(recursive: true);
    final tmp = File('${_file.path}.tmp');
    await tmp.writeAsString(envelope);
    await tmp.rename(_file.path);
  }

  Future<void> _shredFile(File target) async {
    if (!await target.exists()) return;
    final len = await target.length();
    if (len > 0) {
      await target.writeAsBytes(Uint8List(len), flush: true);
    }
    await target.delete();
  }

  @override
  Future<void> insert(Command c) async {
    (await _load())[c.commandId] = c;
    await _save();
  }

  @override
  Future<void> update(Command c) => insert(c);

  @override
  Future<void> delete(String commandId) async {
    (await _load()).remove(commandId);
    await _save();
  }

  @override
  Future<List<Command>> all() async => (await _load()).values.toList();

  @override
  Future<void> clear() async {
    _cache = {};
    await _shredFile(_file);
    final tmp = File('${_file.path}.tmp');
    await _shredFile(tmp);
    if (legacyPlaintextFile != null) {
      await _shredFile(legacyPlaintextFile!);
    }
    await _keyStore.deleteKey();
  }
}
