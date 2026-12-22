import 'package:flutter/material.dart';

import 'features/game_space/presentation/game_space_screen.dart';

void main() {
  runApp(const MainApp());
}

class MainApp extends StatelessWidget {
  const MainApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'Game Space Translator',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        useMaterial3: true,
        colorSchemeSeed: const Color(0xFF00E5FF),
        brightness: Brightness.dark,
      ),
      home: const GameSpaceScreen(),
    );
  }
}
