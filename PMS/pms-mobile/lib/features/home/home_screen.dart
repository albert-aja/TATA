import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/auth/auth_controller.dart';

class HomeScreen extends ConsumerWidget {
  const HomeScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final me = ref.watch(authControllerProvider).me;
    return Scaffold(
      appBar: AppBar(
        title: const Text('TATA Production'),
        actions: [
          if (me?.can('NOTIF_VIEW') ?? false)
            IconButton(
              tooltip: 'Notifications',
              icon: const Icon(Icons.notifications_outlined),
              onPressed: () => context.push('/notifications'),
            ),
          IconButton(
            tooltip: 'Sign out',
            icon: const Icon(Icons.logout),
            onPressed: () => ref.read(authControllerProvider.notifier).signOut(),
          ),
        ],
      ),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          Text('Hello, ${me?.fullName ?? ''}', style: Theme.of(context).textTheme.titleLarge),
          const SizedBox(height: 16),
          if (me?.can('APPROVAL_VIEW') ?? false)
            Card(
              child: ListTile(
                leading: const Icon(Icons.approval),
                title: const Text('Approvals'),
                onTap: () => context.push('/approvals'),
              ),
            ),
          if (me?.can('INV_VIEW') ?? false)
            Card(
              child: ListTile(
                leading: const Icon(Icons.qr_code_scanner),
                title: const Text('Scan / stock lookup'),
                onTap: () => context.push('/lookup'),
              ),
            ),
          if (me?.can('INV_RECEIVE') ?? false)
            Card(
              child: ListTile(
                leading: const Icon(Icons.move_to_inbox),
                title: const Text('Receive goods'),
                onTap: () => context.push('/warehouse/receive'),
              ),
            ),
          if ((me?.can('INV_PUTAWAY') ?? false) || (me?.can('INV_PALLET') ?? false))
            Card(
              child: ListTile(
                leading: const Icon(Icons.pallet),
                title: const Text('Putaway & labels'),
                onTap: () => context.push('/warehouse/putaway'),
              ),
            ),
          if (me?.can('INV_TRANSFER') ?? false)
            Card(
              child: ListTile(
                leading: const Icon(Icons.swap_horiz),
                title: const Text('Internal transfers'),
                onTap: () => context.push('/warehouse/transfers'),
              ),
            ),
          if (me?.can('INV_COUNT') ?? false)
            Card(
              child: ListTile(
                leading: const Icon(Icons.inventory),
                title: const Text('Stock counts'),
                onTap: () => context.push('/warehouse/counts'),
              ),
            ),
          if (me?.can('WO_VIEW') ?? false) ...[
            Card(
              child: ListTile(
                leading: const Icon(Icons.precision_manufacturing),
                title: const Text('Work orders'),
                onTap: () => context.push('/work-orders'),
              ),
            ),
            Card(
              child: ListTile(
                leading: const Icon(Icons.account_tree),
                title: const Text('Genealogy trace'),
                onTap: () => context.push('/trace'),
              ),
            ),
          ],
          if (me?.can('DOWNTIME_VIEW') ?? false)
            Card(
              child: ListTile(
                leading: const Icon(Icons.pause_circle_outline),
                title: const Text('Downtime'),
                onTap: () => context.push('/downtime'),
              ),
            ),
          if ((me?.can('WO_VIEW') ?? false) || (me?.can('DOWNTIME_VIEW') ?? false))
            Card(
              child: ListTile(
                leading: const Icon(Icons.tablet_android),
                title: const Text('Station mode'),
                onTap: () => context.push('/station'),
              ),
            ),
          if (me?.can('QC_VIEW') ?? false)
            Card(
              child: ListTile(
                leading: const Icon(Icons.fact_check_outlined),
                title: const Text('Quality inspections'),
                onTap: () => context.push('/qc/inspections'),
              ),
            ),
          Card(
            child: ListTile(
              leading: const Icon(Icons.sync),
              title: const Text('Offline queue'),
              onTap: () => context.push('/queue'),
            ),
          ),
        ],
      ),
    );
  }
}
