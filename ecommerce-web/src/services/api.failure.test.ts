import axios from 'axios';
import { describe, expect, it } from 'vitest';

axios.defaults.adapter = () => Promise.reject(new Error('server down'));
const { storefrontApi } = await import('./api');

describe('storefront API when the server is down (demo mode off)', () => {
  it.each([
    ['checkout', () => storefrontApi.checkout({})],
    ['payment', () => storefrontApi.simulatePayment('1')],
    ['order', () => storefrontApi.getOrder('SO-1')],
    ['pickup pass', () => storefrontApi.getPickupPass('SO-1')],
    ['products', () => storefrontApi.getProducts()],
    ['product detail', () => storefrontApi.getProductDetail('prd-1')],
    ['cart', () => storefrontApi.addToCart('v1', 1)],
    ['payment methods', () => storefrontApi.getPaymentMethods()],
    ['wishlist', () => storefrontApi.getWishlist()],
    ['reviews', () => storefrontApi.getProductReviews('prd-1')],
  ])('reports the failure for %s instead of inventing data', async (_name, call) => {
    await expect(call()).rejects.toThrow();
  });
});
