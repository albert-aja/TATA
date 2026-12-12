import 'package:material_ui/material_ui.dart';
import 'package:go_router/go_router.dart';
import 'package:mobile_scanner/mobile_scanner.dart';

/// Camera scan. Pops with the first code read. Manual entry stays on the lookup screen.
class ScanScreen extends StatefulWidget {
  const ScanScreen({super.key});

  @override
  State<ScanScreen> createState() => _ScanScreenState();
}

class _ScanScreenState extends State<ScanScreen> {
  bool _done = false;

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('Scan code')),
      body: MobileScanner(
        onDetect: (capture) {
          if (_done) return;
          final code = capture.barcodes.map((b) => b.rawValue).whereType<String>().firstOrNull;
          if (code == null || code.trim().isEmpty) return;
          _done = true;
          context.pop(code.trim());
        },
        errorBuilder: (context, error) => const Center(child: Text('Camera not available. Type the code instead.')),
      ),
    );
  }
}
