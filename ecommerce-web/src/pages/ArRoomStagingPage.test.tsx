// @vitest-environment jsdom
import React from 'react';
import { render, screen, fireEvent, cleanup, waitFor } from '@testing-library/react';
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { MemoryRouter } from 'react-router-dom';
import { ArRoomStagingPage } from './ArRoomStagingPage';
import { I18nProvider } from '../i18n';

const mockAddToCart = vi.fn().mockResolvedValue(undefined);

vi.mock('../context/CartContext', () => ({
  useCart: () => ({
    cart: {
      cartId: 'c-1',
      items: [],
      totalItemCount: 0,
      subtotalAmount: 0,
      estimatedTax: 0,
      totalAmount: 0,
    },
    isLoading: false,
    addToCart: mockAddToCart,
    updateQuantity: vi.fn(),
    removeItem: vi.fn(),
    clearCart: vi.fn(),
    refreshCart: vi.fn(),
  }),
}));

vi.mock('../services/api', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../services/api')>();
  return {
    ...actual,
    storefrontApi: {
      ...actual.storefrontApi,
      getArRoomSetPresets: vi.fn().mockResolvedValue([]),
    },
  };
});

describe('ArRoomStagingPage', () => {
  beforeEach(() => {
    mockAddToCart.mockClear();
    HTMLCanvasElement.prototype.getContext = vi.fn().mockReturnValue({
      clearRect: vi.fn(),
      fillRect: vi.fn(),
      strokeRect: vi.fn(),
      createLinearGradient: vi.fn().mockReturnValue({ addColorStop: vi.fn() }),
      save: vi.fn(),
      restore: vi.fn(),
      beginPath: vi.fn(),
      moveTo: vi.fn(),
      lineTo: vi.fn(),
      stroke: vi.fn(),
      fill: vi.fn(),
      closePath: vi.fn(),
      fillText: vi.fn(),
    });
  });

  afterEach(() => {
    cleanup();
  });

  it('renders 3-item living room preset with optimal collision-free status and 8% bundle savings', () => {
    render(
      <I18nProvider>
        <MemoryRouter>
          <ArRoomStagingPage />
        </MemoryRouter>
      </I18nProvider>
    );

    expect(screen.getByText(/Susun Paket Ruang Tamu & Cek Tabrakan/i)).toBeDefined();
    expect(screen.getByText(/Tata Letak Optimal & Bebas Tabrakan/i)).toBeDefined();
    expect(screen.getByText(/Furnitur di Ruangan \(3\)/i)).toBeDefined();
    expect(screen.getByText(/Hemat 8%/i)).toBeDefined();
  });

  it('detects collision when moving item into another and resolves via Auto-Arrange', () => {
    render(
      <I18nProvider>
        <MemoryRouter>
          <ArRoomStagingPage />
        </MemoryRouter>
      </I18nProvider>
    );

    // Move first item (Sofa at z=75) directly onto Coffee Table (z=195)
    const posZInput = screen.getByLabelText(/Posisi Z \(cm\)/i) as HTMLInputElement;
    fireEvent.change(posZInput, { target: { value: '195' } });

    expect(screen.getByText(/Terdeteksi Tabrakan Furnitur/i)).toBeDefined();

    const autoArrangeBtn = screen.getByText(/Atur Otomatis \(Bebas Tabrakan\)/i);
    fireEvent.click(autoArrangeBtn);

    expect(screen.getByText(/Tata Letak Optimal & Bebas Tabrakan/i)).toBeDefined();
  });

  it('adds all staged living room bundle items to cart on 1-click button', async () => {
    render(
      <I18nProvider>
        <MemoryRouter>
          <ArRoomStagingPage />
        </MemoryRouter>
      </I18nProvider>
    );

    const addBtn = screen.getByText(/Tambah Paket ke Keranjang/i);
    fireEvent.click(addBtn);

    await waitFor(() => {
      expect(mockAddToCart).toHaveBeenCalledTimes(3);
      expect(screen.getByText(/Seluruh furnitur paket berhasil ditambahkan ke keranjang!/i)).toBeDefined();
    });
  });
});
