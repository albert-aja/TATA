import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pms_mobile/core/auth/auth_controller.dart';
import 'package:pms_mobile/core/network/api_error.dart';
import 'package:pms_mobile/core/offline/command.dart';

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

  testWidgets('sign out wipes queued commands while 401 session expiry preserves them', (tester) async {
    final store = await pumpApp(tester, api: FakeApi(), signedInAs: staff);
    await store.insert(Command(commandId: 'offline-1', type: 'wo.start', payload: {'woId': 'wo1'}));
    expect(await store.all(), hasLength(1));

    // 401 expiry keeps offline queue intact for re-login
    final container = ProviderScope.containerOf(tester.element(find.text('Hello, Ani')));
    await container.read(authControllerProvider.notifier).onUnauthorized();
    await tester.pumpAndSettle();
    expect(find.text('Sign in'), findsOneWidget);
    expect(await store.all(), hasLength(1));

    // Re-sign-in and tap Sign out -> queue is wiped
    await signIn(tester);
    expect(find.text('Hello, Ani'), findsOneWidget);
    await tester.tap(find.byTooltip('Sign out'));
    await tester.pumpAndSettle();
    expect(find.text('Sign in'), findsOneWidget);
    expect(await store.all(), isEmpty);
  });
}
