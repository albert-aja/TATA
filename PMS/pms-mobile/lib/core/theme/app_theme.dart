import 'package:material_ui/material_ui.dart';

// TATA brand: deep navy, warm alabaster, muted copper, slate charcoal.
const brandNavy = Color(0xFF13293D);
const brandAlabaster = Color(0xFFF7F5F0);
const brandCopper = Color(0xFFB86B43);
const brandCharcoal = Color(0xFF2C353D);

ThemeData buildTheme() {
  final scheme = ColorScheme.fromSeed(
    seedColor: brandNavy,
    primary: brandNavy,
    secondary: brandCopper,
    surface: brandAlabaster,
    onSurface: brandCharcoal,
  );
  return ThemeData(
    colorScheme: scheme,
    scaffoldBackgroundColor: brandAlabaster,
    appBarTheme: const AppBarTheme(backgroundColor: brandNavy, foregroundColor: Colors.white),
    filledButtonTheme: FilledButtonThemeData(
      style: FilledButton.styleFrom(minimumSize: const Size.fromHeight(48)),
    ),
    inputDecorationTheme: const InputDecorationTheme(border: OutlineInputBorder()),
    useMaterial3: true,
  );
}
