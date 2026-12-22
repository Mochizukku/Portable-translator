import 'package:flutter/material.dart';

import '../domain/game_profile.dart';

class ProfileEditorScreen extends StatefulWidget {
  const ProfileEditorScreen({super.key, required this.initialProfile});

  final GameProfile initialProfile;

  @override
  State<ProfileEditorScreen> createState() => _ProfileEditorScreenState();
}

class _ProfileEditorScreenState extends State<ProfileEditorScreen> {
  late SourceLanguage _sourceLang;
  late OcrScript _ocrScript;
  late CaptureMode _captureMode;
  late Map<String, String> _glossary;

  @override
  void initState() {
    super.initState();
    _sourceLang = widget.initialProfile.sourceLang;
    _ocrScript = widget.initialProfile.ocrScript;
    _captureMode = widget.initialProfile.captureMode;
    _glossary = Map<String, String>.of(widget.initialProfile.glossary);
  }

  void _save() {
    Navigator.pop(
      context,
      widget.initialProfile.copyWith(
        sourceLang: _sourceLang,
        ocrScript: _ocrScript,
        captureMode: _captureMode,
        glossary: _glossary,
      ),
    );
  }

  Future<void> _showGlossaryDialog({String? initialKey, String? initialVal}) async {
    final keyCtrl = TextEditingController(text: initialKey ?? '');
    final valCtrl = TextEditingController(text: initialVal ?? '');

    final saved = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text(initialKey == null ? 'Add Glossary Term' : 'Edit Term'),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            TextField(
              controller: keyCtrl,
              decoration: const InputDecoration(
                labelText: 'Source / Raw Term',
                hintText: 'e.g. 豌豆射手 or Peashooter',
              ),
            ),
            const SizedBox(height: 12),
            TextField(
              controller: valCtrl,
              decoration: const InputDecoration(
                labelText: 'Preferred English Term',
                hintText: 'e.g. Peashooter',
              ),
            ),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('Cancel'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, true),
            child: const Text('Save'),
          ),
        ],
      ),
    );

    if (saved == true) {
      final k = keyCtrl.text.trim();
      final v = valCtrl.text.trim();
      if (k.isNotEmpty && v.isNotEmpty) {
        setState(() {
          if (initialKey != null && initialKey != k) {
            _glossary.remove(initialKey);
          }
          _glossary[k] = v;
        });
      }
    }
    keyCtrl.dispose();
    valCtrl.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final entries = _glossary.entries.toList();

    return Scaffold(
      appBar: AppBar(
        title: Text(widget.initialProfile.appName),
        actions: [
          TextButton.icon(
            onPressed: _save,
            icon: const Icon(Icons.check),
            label: const Text('Save'),
          ),
        ],
      ),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          Text(
            widget.initialProfile.packageName,
            style: Theme.of(context).textTheme.bodySmall,
          ),
          const SizedBox(height: 16),
          const _SectionTitle('Source Language'),
          const SizedBox(height: 8),
          SegmentedButton<SourceLanguage>(
            segments: [
              for (final lang in SourceLanguage.values)
                ButtonSegment(value: lang, label: Text(lang.label)),
            ],
            selected: {_sourceLang},
            onSelectionChanged: (sel) {
              final next = sel.first;
              setState(() {
                _sourceLang = next;
                _ocrScript = next.defaultScript;
              });
            },
          ),
          const SizedBox(height: 20),
          const _SectionTitle('OCR Script'),
          const SizedBox(height: 8),
          SegmentedButton<OcrScript>(
            segments: [
              for (final script in OcrScript.values)
                ButtonSegment(value: script, label: Text(script.label)),
            ],
            selected: {_ocrScript},
            onSelectionChanged: (sel) => setState(() => _ocrScript = sel.first),
          ),
          const SizedBox(height: 20),
          const _SectionTitle('Default Capture Mode'),
          const SizedBox(height: 8),
          SegmentedButton<CaptureMode>(
            segments: [
              for (final mode in CaptureMode.values)
                ButtonSegment(value: mode, label: Text(mode.label)),
            ],
            selected: {_captureMode},
            onSelectionChanged: (sel) => setState(() => _captureMode = sel.first),
          ),
          const SizedBox(height: 24),
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              const _SectionTitle('Game Glossary Overrides'),
              FilledButton.tonalIcon(
                onPressed: () => _showGlossaryDialog(),
                icon: const Icon(Icons.add, size: 18),
                label: const Text('Add Term'),
              ),
            ],
          ),
          const SizedBox(height: 8),
          if (entries.isEmpty)
            const Card(
              child: Padding(
                padding: EdgeInsets.all(16),
                child: Text(
                  'No glossary terms yet. Add game-specific names or skills to enforce consistent translations.',
                ),
              ),
            )
          else
            Card(
              child: Column(
                children: [
                  for (final entry in entries)
                    ListTile(
                      title: Text(entry.key),
                      subtitle: Text('→ ${entry.value}'),
                      onTap: () => _showGlossaryDialog(
                        initialKey: entry.key,
                        initialVal: entry.value,
                      ),
                      trailing: IconButton(
                        icon: const Icon(Icons.delete_outline),
                        onPressed: () =>
                            setState(() => _glossary.remove(entry.key)),
                      ),
                    ),
                ],
              ),
            ),
        ],
      ),
    );
  }
}

class _SectionTitle extends StatelessWidget {
  const _SectionTitle(this.text);

  final String text;

  @override
  Widget build(BuildContext context) =>
      Text(text, style: Theme.of(context).textTheme.titleSmall);
}
