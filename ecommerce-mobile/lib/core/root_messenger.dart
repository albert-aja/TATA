import 'package:material_ui/material_ui.dart';

/// Lets state classes without a BuildContext show a failure to the customer.
final rootMessengerKey = GlobalKey<ScaffoldMessengerState>();

void showRootError(String Function(BuildContext context) message) {
  final messenger = rootMessengerKey.currentState;
  if (messenger == null) return;
  messenger.showSnackBar(
    SnackBar(
      content: Text(message(messenger.context)),
      backgroundColor: Colors.red,
    ),
  );
}
