import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../core/auth/auth_controller.dart';
import '../core/network/models.dart';
import '../core/scanner/scan_screen.dart';
import '../features/adjustment/adjustment_screen.dart';
import '../features/adjustment/queue_screen.dart';
import '../features/approvals/approvals_screen.dart';
import '../features/downtime/downtime_screen.dart';
import '../features/home/home_screen.dart';
import '../features/login/login_screen.dart';
import '../features/notifications/notifications_screen.dart';
import '../features/qc/qc_inspection_detail_screen.dart';
import '../features/qc/qc_inspection_list_screen.dart';
import '../features/station/station_screen.dart';
import '../features/stock_lookup/stock_lookup_screen.dart';
import '../features/trace/trace_screen.dart';
import '../features/warehouse/putaway_screen.dart';
import '../features/warehouse/receive_screen.dart';
import '../features/warehouse/stock_count_screen.dart';
import '../features/warehouse/transfer_screen.dart';
import '../features/work_orders/wo_consume_scrap_screen.dart';
import '../features/work_orders/wo_defect_screen.dart';
import '../features/work_orders/wo_output_screen.dart';
import '../features/work_orders/work_order_detail_screen.dart';
import '../features/work_orders/work_order_lookup_screen.dart';

final routerProvider = Provider<GoRouter>((ref) {
  final signedIn = ValueNotifier<bool>(ref.read(authControllerProvider).status == AuthStatus.signedIn);
  ref.listen(authControllerProvider, (_, next) => signedIn.value = next.status == AuthStatus.signedIn);
  ref.onDispose(signedIn.dispose);

  return GoRouter(
    refreshListenable: signedIn,
    redirect: (context, state) {
      final atLogin = state.matchedLocation == '/login';
      if (!signedIn.value) return atLogin ? null : '/login';
      return atLogin ? '/' : null;
    },
    routes: [
      GoRoute(path: '/login', builder: (_, _) => const LoginScreen()),
      GoRoute(path: '/', builder: (_, _) => const HomeScreen()),
      GoRoute(path: '/scan', builder: (_, _) => const ScanScreen()),
      GoRoute(path: '/lookup', builder: (_, _) => const StockLookupScreen()),
      GoRoute(
        path: '/adjust',
        builder: (_, state) => AdjustmentScreen(args: state.extra! as AdjustArgs),
      ),
      GoRoute(path: '/queue', builder: (_, _) => const QueueScreen()),
      GoRoute(path: '/approvals', builder: (_, _) => const ApprovalsScreen()),
      GoRoute(path: '/notifications', builder: (_, _) => const NotificationsScreen()),
      GoRoute(path: '/downtime', builder: (_, _) => const DowntimeScreen()),
      GoRoute(
        path: '/station',
        builder: (_, state) => StationScreen(initialWorkstationId: state.uri.queryParameters['workstationId']),
      ),
      GoRoute(path: '/work-orders', builder: (_, _) => const WorkOrderLookupScreen()),
      GoRoute(
        path: '/work-orders/:id',
        builder: (_, state) => WorkOrderDetailScreen(woId: state.pathParameters['id']!),
      ),
      GoRoute(
        path: '/work-orders/:id/consume',
        builder: (_, state) => WoConsumeScrapScreen(workOrder: state.extra! as WorkOrderDetail, mode: 'consume'),
      ),
      GoRoute(
        path: '/work-orders/:id/scrap',
        builder: (_, state) => WoConsumeScrapScreen(workOrder: state.extra! as WorkOrderDetail, mode: 'scrap'),
      ),
      GoRoute(
        path: '/work-orders/:id/output',
        builder: (_, state) => WoOutputScreen(workOrder: state.extra! as WorkOrderDetail),
      ),
      GoRoute(
        path: '/work-orders/:id/defect',
        builder: (_, state) => WoDefectScreen(workOrder: state.extra! as WorkOrderDetail),
      ),
      GoRoute(
        path: '/trace',
        builder: (_, state) => TraceScreen(
          initialLotId: state.uri.queryParameters['lotId'],
          initialLotNo: state.uri.queryParameters['lotNo'],
          initialSerialNo: state.uri.queryParameters['serialNo'],
          initialPalletCode: state.uri.queryParameters['palletCode'],
        ),
      ),
      GoRoute(path: '/qc/inspections', builder: (_, _) => const QcInspectionListScreen()),
      GoRoute(
        path: '/qc/inspections/:id',
        builder: (_, state) => QcInspectionDetailScreen(inspectionId: state.pathParameters['id']!),
      ),
      GoRoute(path: '/warehouse/receive', builder: (_, _) => const ReceiveScreen()),
      GoRoute(path: '/warehouse/putaway', builder: (_, _) => const PutawayScreen()),
      GoRoute(path: '/warehouse/transfers', builder: (_, _) => const TransferScreen()),
      GoRoute(path: '/warehouse/counts', builder: (_, _) => const StockCountScreen()),
    ],
  );
});
