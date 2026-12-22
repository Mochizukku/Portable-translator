import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import '../../../services/native_overlay_channel.dart';
import '../data/profile_repository.dart';
import '../domain/game_profile.dart';

class GameSpaceController extends ChangeNotifier {
  GameSpaceController({
    NativeOverlayChannel? channel,
    ProfileRepository? repository,
  }) : _channel = channel ?? NativeOverlayChannel() {
    _repository = repository ?? ProfileRepository(_channel);
  }

  final NativeOverlayChannel _channel;
  late final ProfileRepository _repository;

  List<GameProfile> _profiles = const [];
  bool _isLoading = true;
  bool _hasOverlayPermission = false;
  bool _isOverlayRunning = false;
  String? _activePackageName;
  String? _errorMessage;

  List<GameProfile> get profiles => _profiles;
  bool get isLoading => _isLoading;
  bool get hasOverlayPermission => _hasOverlayPermission;
  bool get isOverlayRunning => _isOverlayRunning;
  String? get activePackageName => _activePackageName;
  String? get errorMessage => _errorMessage;

  Future<void> init() async {
    _isLoading = true;
    notifyListeners();
    try {
      _profiles = await _repository.loadProfiles();
      await refreshStatus();
    } finally {
      _isLoading = false;
      notifyListeners();
    }
  }

  Future<void> refreshStatus() async {
    try {
      _hasOverlayPermission = await _channel.hasOverlayPermission();
      _isOverlayRunning = await _channel.isOverlayRunning();
      if (!_isOverlayRunning) _activePackageName = null;
    } on PlatformException catch (e) {
      _errorMessage = e.message;
    }
    notifyListeners();
  }

  Future<void> requestOverlayPermission() async {
    await _channel.requestOverlayPermission();
  }

  Future<List<InstalledAppInfo>> fetchInstalledApps() =>
      _channel.listInstalledApps();

  Future<void> upsertProfile(GameProfile profile) async {
    final next = List<GameProfile>.of(_profiles);
    final idx = next.indexWhere((p) => p.packageName == profile.packageName);
    if (idx >= 0) {
      next[idx] = profile;
    } else {
      next.insert(0, profile);
    }
    _profiles = next;
    await _repository.saveProfiles(_profiles);

    if (_isOverlayRunning && _activePackageName == profile.packageName) {
      await _channel.updateProfile(profile.toJsonString());
    }
    notifyListeners();
  }

  Future<void> deleteProfile(String packageName) async {
    _profiles = _profiles.where((p) => p.packageName != packageName).toList();
    await _repository.saveProfiles(_profiles);
    if (_activePackageName == packageName && _isOverlayRunning) {
      await stopOverlay();
    }
    notifyListeners();
  }

  Future<String?> launchWithOverlay(GameProfile profile) async {
    _errorMessage = null;
    final permitted = await _channel.hasOverlayPermission();
    _hasOverlayPermission = permitted;
    if (!permitted) {
      notifyListeners();
      return 'Grant "Display over other apps" permission first.';
    }

    try {
      final started = await _channel.startOverlay(profile.toJsonString());
      if (!started) {
        return 'Overlay failed to start.';
      }
      _isOverlayRunning = true;
      _activePackageName = profile.packageName;
      notifyListeners();

      await _channel.launchGame(profile.packageName);
      return null;
    } on PlatformException catch (e) {
      return e.message ?? 'Failed to start overlay or launch game.';
    }
  }

  Future<void> stopOverlay() async {
    await _channel.stopOverlay();
    _isOverlayRunning = false;
    _activePackageName = null;
    notifyListeners();
  }
}
