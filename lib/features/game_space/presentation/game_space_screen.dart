import 'package:flutter/material.dart';

import '../../../services/native_overlay_channel.dart';
import '../domain/game_profile.dart';
import 'app_picker_sheet.dart';
import 'game_space_controller.dart';
import 'profile_editor_screen.dart';

class GameSpaceScreen extends StatefulWidget {
  const GameSpaceScreen({super.key});

  @override
  State<GameSpaceScreen> createState() => _GameSpaceScreenState();
}

class _GameSpaceScreenState extends State<GameSpaceScreen>
    with WidgetsBindingObserver {
  final _controller = GameSpaceController();

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _controller.init();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      _controller.refreshStatus();
    }
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _controller.dispose();
    super.dispose();
  }

  Future<void> _importGame() async {
    final picked = await showModalBottomSheet<InstalledAppInfo>(
      context: context,
      isScrollControlled: true,
      builder: (_) => AppPickerSheet(
        fetchApps: _controller.fetchInstalledApps,
        existingPackages: {
          for (final p in _controller.profiles) p.packageName,
        },
      ),
    );
    if (picked == null || !mounted) return;

    final existing = _controller.profiles
        .where((p) => p.packageName == picked.packageName)
        .firstOrNull;
    final initial =
        existing ??
        GameProfile(packageName: picked.packageName, appName: picked.appName);
    await _editProfile(initial);
  }

  Future<void> _editProfile(GameProfile profile) async {
    final updated = await Navigator.push<GameProfile>(
      context,
      MaterialPageRoute(
        builder: (_) => ProfileEditorScreen(initialProfile: profile),
      ),
    );
    if (updated != null) {
      await _controller.upsertProfile(updated);
    }
  }

  Future<void> _launchGame(GameProfile profile) async {
    final error = await _controller.launchWithOverlay(profile);
    if (error != null && mounted) {
      ScaffoldMessenger.of(
        context,
      ).showSnackBar(SnackBar(content: Text(error)));
    }
  }

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: _controller,
      builder: (context, _) {
        return Scaffold(
          appBar: AppBar(
            title: const Text('Game Space Translator'),
            actions: [
              if (_controller.isOverlayRunning)
                TextButton.icon(
                  onPressed: _controller.stopOverlay,
                  icon: const Icon(Icons.stop_circle_outlined),
                  label: const Text('Stop Overlay'),
                ),
            ],
          ),
          floatingActionButton: FloatingActionButton.extended(
            onPressed: _importGame,
            icon: const Icon(Icons.add),
            label: const Text('Add Game'),
          ),
          body: _controller.isLoading
              ? const Center(child: CircularProgressIndicator())
              : ListView(
                  padding: const EdgeInsets.fromLTRB(16, 12, 16, 88),
                  children: [
                    if (!_controller.hasOverlayPermission)
                      _PermissionBanner(
                        onGrant: _controller.requestOverlayPermission,
                      ),
                    if (_controller.isOverlayRunning)
                      _ActiveOverlayBanner(
                        onStop: _controller.stopOverlay,
                      ),
                    if (_controller.profiles.isEmpty)
                      const _EmptyLibraryCard()
                    else
                      for (final profile in _controller.profiles)
                        _GameProfileCard(
                          profile: profile,
                          isActive:
                              _controller.isOverlayRunning &&
                              _controller.activePackageName ==
                                  profile.packageName,
                          onLaunch: () => _launchGame(profile),
                          onEdit: () => _editProfile(profile),
                          onDelete: () =>
                              _controller.deleteProfile(profile.packageName),
                        ),
                  ],
                ),
        );
      },
    );
  }
}

class _PermissionBanner extends StatelessWidget {
  const _PermissionBanner({required this.onGrant});

  final VoidCallback onGrant;

  @override
  Widget build(BuildContext context) {
    return Card(
      color: Theme.of(context).colorScheme.errorContainer,
      margin: const EdgeInsets.only(bottom: 12),
      child: ListTile(
        leading: const Icon(Icons.layers_outlined),
        title: const Text('Overlay Permission Required'),
        subtitle: const Text(
          'Allow displaying the edge translator handle over games.',
        ),
        trailing: FilledButton(onPressed: onGrant, child: const Text('Grant')),
      ),
    );
  }
}

class _ActiveOverlayBanner extends StatelessWidget {
  const _ActiveOverlayBanner({required this.onStop});

  final VoidCallback onStop;

  @override
  Widget build(BuildContext context) {
    return Card(
      color: Theme.of(context).colorScheme.primaryContainer,
      margin: const EdgeInsets.only(bottom: 12),
      child: ListTile(
        leading: const Icon(Icons.translate),
        title: const Text('Edge Handle Active'),
        subtitle: const Text('Drag the right-edge pill inward while in-game.'),
        trailing: OutlinedButton(onPressed: onStop, child: const Text('Stop')),
      ),
    );
  }
}

class _EmptyLibraryCard extends StatelessWidget {
  const _EmptyLibraryCard();

  @override
  Widget build(BuildContext context) {
    return const Card(
      child: Padding(
        padding: EdgeInsets.all(24),
        child: Column(
          children: [
            Icon(Icons.sports_esports_outlined, size: 44),
            SizedBox(height: 12),
            Text('No games added yet'),
            SizedBox(height: 6),
            Text(
              'Tap "Add Game" to import an installed game and configure its translation profile.',
              textAlign: TextAlign.center,
            ),
          ],
        ),
      ),
    );
  }
}

class _GameProfileCard extends StatelessWidget {
  const _GameProfileCard({
    required this.profile,
    required this.isActive,
    required this.onLaunch,
    required this.onEdit,
    required this.onDelete,
  });

  final GameProfile profile;
  final bool isActive;
  final VoidCallback onLaunch;
  final VoidCallback onEdit;
  final VoidCallback onDelete;

  @override
  Widget build(BuildContext context) {
    return Card(
      margin: const EdgeInsets.only(bottom: 12),
      child: Padding(
        padding: const EdgeInsets.all(14),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        profile.appName,
                        style: Theme.of(context).textTheme.titleMedium,
                      ),
                      Text(
                        profile.packageName,
                        style: Theme.of(context).textTheme.bodySmall,
                        overflow: TextOverflow.ellipsis,
                      ),
                    ],
                  ),
                ),
                if (isActive) const Chip(label: Text('Running')),
              ],
            ),
            const SizedBox(height: 10),
            Wrap(
              spacing: 8,
              runSpacing: 6,
              children: [
                Chip(label: Text('${profile.sourceLang.label} → EN')),
                Chip(label: Text('OCR: ${profile.ocrScript.label}')),
                Chip(label: Text(profile.captureMode.label)),
                if (profile.glossary.isNotEmpty)
                  Chip(label: Text('${profile.glossary.length} glossary')),
              ],
            ),
            const SizedBox(height: 12),
            Row(
              children: [
                FilledButton.icon(
                  onPressed: onLaunch,
                  icon: const Icon(Icons.play_arrow),
                  label: const Text('Launch'),
                ),
                const SizedBox(width: 8),
                OutlinedButton.icon(
                  onPressed: onEdit,
                  icon: const Icon(Icons.tune, size: 18),
                  label: const Text('Profile'),
                ),
                const Spacer(),
                IconButton(
                  onPressed: onDelete,
                  icon: const Icon(Icons.delete_outline),
                  tooltip: 'Remove game',
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}
