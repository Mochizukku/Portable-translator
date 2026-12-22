import 'dart:convert';

enum SourceLanguage {
  zh('zh', 'Chinese', OcrScript.chinese),
  ja('ja', 'Japanese', OcrScript.japanese),
  id('id', 'Indonesian', OcrScript.latin);

  const SourceLanguage(this.code, this.label, this.defaultScript);

  final String code;
  final String label;
  final OcrScript defaultScript;

  static SourceLanguage fromCode(String? code) => switch (code) {
    'ja' => SourceLanguage.ja,
    'id' => SourceLanguage.id,
    _ => SourceLanguage.zh,
  };
}

enum OcrScript {
  chinese('chinese', 'Chinese'),
  japanese('japanese', 'Japanese'),
  latin('latin', 'Latin');

  const OcrScript(this.code, this.label);

  final String code;
  final String label;

  static OcrScript fromCode(String? code) => switch (code) {
    'japanese' => OcrScript.japanese,
    'latin' => OcrScript.latin,
    _ => OcrScript.chinese,
  };
}

enum CaptureMode {
  full('full', 'Full Screen'),
  region('region', 'Region'),
  live('live', 'Live');

  const CaptureMode(this.code, this.label);

  final String code;
  final String label;

  static CaptureMode fromCode(String? code) => switch (code) {
    'region' => CaptureMode.region,
    'live' => CaptureMode.live,
    _ => CaptureMode.full,
  };
}

class GameProfile {
  const GameProfile({
    required this.packageName,
    required this.appName,
    this.sourceLang = SourceLanguage.zh,
    this.ocrScript = OcrScript.chinese,
    this.captureMode = CaptureMode.full,
    this.glossary = const {},
  });

  final String packageName;
  final String appName;
  final SourceLanguage sourceLang;
  final OcrScript ocrScript;
  final CaptureMode captureMode;
  final Map<String, String> glossary;

  GameProfile copyWith({
    String? appName,
    SourceLanguage? sourceLang,
    OcrScript? ocrScript,
    CaptureMode? captureMode,
    Map<String, String>? glossary,
  }) => GameProfile(
    packageName: packageName,
    appName: appName ?? this.appName,
    sourceLang: sourceLang ?? this.sourceLang,
    ocrScript: ocrScript ?? this.ocrScript,
    captureMode: captureMode ?? this.captureMode,
    glossary: glossary ?? this.glossary,
  );

  Map<String, Object?> toJson() => {
    'packageName': packageName,
    'appName': appName,
    'sourceLang': sourceLang.code,
    'ocrScript': ocrScript.code,
    'captureMode': captureMode.code,
    'glossary': glossary,
  };

  String toJsonString() => jsonEncode(toJson());

  factory GameProfile.fromJson(Map<String, Object?> json) {
    final lang = SourceLanguage.fromCode(json['sourceLang'] as String?);
    final rawGlossary = json['glossary'];
    final glossary = <String, String>{};
    if (rawGlossary is Map) {
      for (final entry in rawGlossary.entries) {
        final k = entry.key?.toString() ?? '';
        final v = entry.value?.toString() ?? '';
        if (k.isNotEmpty && v.isNotEmpty) glossary[k] = v;
      }
    }

    return GameProfile(
      packageName: json['packageName'] as String? ?? '',
      appName: json['appName'] as String? ?? (json['packageName'] as String? ?? ''),
      sourceLang: lang,
      ocrScript: json['ocrScript'] is String
          ? OcrScript.fromCode(json['ocrScript'] as String)
          : lang.defaultScript,
      captureMode: CaptureMode.fromCode(json['captureMode'] as String?),
      glossary: glossary,
    );
  }
}
