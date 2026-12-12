import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pms_mobile/core/network/api_error.dart';

import 'helpers.dart';

Future<void> signIn(WidgetTester tester) async {
  await tester.enterText(find.byType(TextField).at(0), 'ani@tata.test');
  await tester.enterText(find.byType(TextField).at(1), 'secret');
  await tester.tap(find.text('Sign in'));
  await tester.pumpAndSettle();
}

void main() {
  testWidgets('starts on the login screen when signed out', (tester) async {
    await pumpApp(tester, api: FakeApi());
    expect(find.text('Sign in'), findsOneWidget);
  });

  testWidgets('bad credentials show an error', (tester) async {
    await pumpApp(tester,
        api: FakeApi(), gateway: FakeGateway(signInError: const BusinessError(400, 'Invalid email or password')));
    await signIn(tester);
    expect(find.text('Invalid email or password'), findsOneWidget);
  });

  testWidgets('offline at login shows a clear message and does not crash', (tester) async {
    await pumpApp(tester, api: FakeApi(), gateway: FakeGateway(signInError: const NetworkError('No connection')));
    await signIn(tester);
    expect(find.text('No connection'), findsOneWidget);
  });

  testWidgets('success goes to home', (tester) async {
    await pumpApp(tester, api: FakeApi());
    await signIn(tester);
    expect(find.text('Hello, Ani'), findsOneWidget);
  });
}
