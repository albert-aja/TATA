import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../core/app_text.dart';
import '../core/root_messenger.dart';
import '../models/cart_model.dart';
import '../models/product_model.dart';
import 'catalog_provider.dart';

class CartNotifier extends Notifier<Cart> {
  @override
  Cart build() {
    Future.microtask(() => loadCart());
    return Cart.empty();
  }

  Future<void> loadCart() =>
      _apply(() => ref.read(apiClientProvider).getCart());

  Future<void> addToCart(
    ProductSummary product, {
    int quantity = 1,
    String? variantId,
  }) => _apply(
    () => ref
        .read(apiClientProvider)
        .addToCart(product, quantity: quantity, variantId: variantId),
  );

  Future<void> updateQuantity(String itemId, int quantity) => _apply(
    () => ref.read(apiClientProvider).updateQuantity(itemId, quantity),
  );

  Future<void> _apply(Future<Cart> Function() request) async {
    try {
      state = await request();
    } catch (_) {
      showRootError(AppText.unableToSaveChangesPleaseTry);
      rethrow;
    }
  }
}

final cartProvider = NotifierProvider<CartNotifier, Cart>(CartNotifier.new);
