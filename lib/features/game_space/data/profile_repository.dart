import 'dart:convert';
import 'dart:io';

import '../../../services/native_overlay_channel.dart';
import '../domain/game_profile.dart';

class ProfileRepository {
  ProfileRepository(this._channel);

  final NativeOverlayChannel _channel;
  File? _cachedFile;

  Future<File> _getStorageFile() async {
    if (_cachedFile != null) return _cachedFile!;
    final dirPath = await _channel.getFilesDir() ?? Directory.systemTemp.path;
    final file = File('$dirPath/game_profiles.json');
    _cachedFile = file;
    return file;
  }

  Future<List<GameProfile>> loadProfiles() async {
    try {
      final file = await _getStorageFile();
      if (!await file.exists()) return const [];
      final content = await file.readAsString();
      if (content.trim().isEmpty) return const [];
      final decoded = jsonDecode(content);
      if (decoded is! List) return const [];
      return [
        for (final item in decoded)
          if (item is Map)
            GameProfile.fromJson(item.cast<String, Object?>()),
      ];
    } catch (_) {
      return const [];
    }
  }

  Future<void> saveProfiles(List<GameProfile> profiles) async {
    final file = await _getStorageFile();
    await file.parent.create(recursive: true);
    final encoded = jsonEncode([for (final p in profiles) p.toJson()]);
    await file.writeAsString(encoded, flush: true);
  }
}
