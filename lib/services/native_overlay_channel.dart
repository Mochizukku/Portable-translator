import 'package:flutter/services.dart';

typedef InstalledAppInfo = ({String packageName, String appName});

class NativeOverlayChannel {
  static const _channel = MethodChannel(
    'com.example.portable_translator/overlay',
  );

  Future<bool> hasOverlayPermission() async =>
      await _channel.invokeMethod<bool>('hasOverlayPermission') ?? false;

  Future<void> requestOverlayPermission() =>
      _channel.invokeMethod<void>('requestOverlayPermission');

  Future<List<InstalledAppInfo>> listInstalledApps() async {
    final raw = await _channel.invokeListMethod<Map<Object?, Object?>>(
      'listInstalledApps',
    );
    if (raw == null) return const [];
    return [
      for (final item in raw)
        if (item['packageName'] is String && item['appName'] is String)
          (
            packageName: item['packageName']! as String,
            appName: item['appName']! as String,
          ),
    ];
  }

  Future<bool> launchGame(String packageName) async =>
      await _channel.invokeMethod<bool>('launchGame', {
        'packageName': packageName,
      }) ??
      false;

  Future<bool> startOverlay(String profileJson) async =>
      await _channel.invokeMethod<bool>('startOverlay', {
        'profileJson': profileJson,
      }) ??
      false;

  Future<bool> stopOverlay() async =>
      await _channel.invokeMethod<bool>('stopOverlay') ?? false;

  Future<bool> updateProfile(String profileJson) async =>
      await _channel.invokeMethod<bool>('updateProfile', {
        'profileJson': profileJson,
      }) ??
      false;

  Future<bool> isOverlayRunning() async =>
      await _channel.invokeMethod<bool>('isOverlayRunning') ?? false;

  Future<String?> getFilesDir() =>
      _channel.invokeMethod<String>('getFilesDir');
}
