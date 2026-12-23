import 'package:dio/dio.dart';
import 'package:ecommerce_mobile/core/api_client.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';

void main() {
  setUp(() => SharedPreferences.setMockInitialValues({}));

  Dio offline() => Dio()
    ..interceptors.add(
      InterceptorsWrapper(
        onRequest: (options, handler) => handler.reject(
          DioException.connectionError(
            requestOptions: options,
            reason: 'offline',
          ),
        ),
      ),
    );

  final api = ApiClient.withTransport(offline(), offline());

  final calls = <String, Future<Object?> Function()>{
    'products': () => api.getProducts(),
    'cart': () => api.getCart(),
    'payment methods': () => api.getPaymentMethods(),
    'branches': () => api.getPickupBranches(),
    'payment': () => api.simulatePayment('SO-1'),
    'order': () => api.findOrder('SO-1'),
    'notifications': () => api.getNotifications(),
    'pickup pass': () => api.getPickupPass('SO-1'),
    'wishlist': () => api.getWishlist(),
    'checkout': () => api.processCheckout(
      customerName: 'A',
      customerPhone: '0812',
      fulfillmentMethod: 'PICKUP',
      fulfillmentPreference: 'COMPLETE',
      paymentMethod: 'QRIS',
    ),
  };

  for (final entry in calls.entries) {
    test('offline ${entry.key} reports failure instead of inventing data', () {
      expectLater(entry.value(), throwsA(anything));
    });
  }
}
