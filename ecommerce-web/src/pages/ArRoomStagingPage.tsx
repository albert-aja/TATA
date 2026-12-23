import React, { useEffect, useMemo, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import {
  AlertTriangle,
  Box,
  Camera,
  CheckCircle2,
  Grid,
  Layers,
  Plus,
  RotateCw,
  ShoppingCart,
  Sparkles,
  Trash2,
  Wand2,
  ZoomIn,
  ZoomOut,
} from 'lucide-react';
import { useI18n } from '../i18n';
import { useCart } from '../context/CartContext';
import { storefrontApi } from '../services/api';
import type { RoomSetPreset, StagedFurnitureItem } from '../types';
import {
  autoArrangeRoomItems,
  DEFAULT_ROOM_SET_PRESETS,
  evaluateRoomStaging,
  getItemBoundingBox,
  STAGING_COLOR_SWATCHES,
  STAGING_FURNITURE_CATALOG,
  type FurnitureCatalogTemplate,
} from '../lib/arRoomStaging';

type ViewMode = '3d' | '2d' | 'ar';

function shadeHex(hex: string, percent: number): string {
  const clean = hex.replace('#', '');
  if (clean.length !== 6) return hex;
  const num = parseInt(clean, 16);
  const amt = Math.round(2.55 * percent);
  const r = Math.min(255, Math.max(0, (num >> 16) + amt));
  const g = Math.min(255, Math.max(0, ((num >> 8) & 0x00ff) + amt));
  const b = Math.min(255, Math.max(0, (num & 0x0000ff) + amt));
  return `#${(0x1000000 + r * 0x10000 + g * 0x100 + b).toString(16).slice(1)}`;
}

export const ArRoomStagingPage: React.FC = () => {
  const { t, locale } = useI18n();
  const formatCurrency = (amount: number) =>
    new Intl.NumberFormat(locale, {
      style: 'currency',
      currency: 'IDR',
      maximumFractionDigits: 0,
    }).format(amount);
  const { addToCart } = useCart();
  const [searchParams] = useSearchParams();

  const [presets, setPresets] = useState<RoomSetPreset[]>(DEFAULT_ROOM_SET_PRESETS);
  const [activePresetCode, setActivePresetCode] = useState<string>('LIVING_SCANDI_SET');
  const [roomWidthCm, setRoomWidthCm] = useState<number>(400);
  const [roomDepthCm, setRoomDepthCm] = useState<number>(360);
  const [items, setItems] = useState<StagedFurnitureItem[]>(() =>
    DEFAULT_ROOM_SET_PRESETS[0].items.map((it) => ({ ...it }))
  );
  const [selectedId, setSelectedId] = useState<string | null>(
    DEFAULT_ROOM_SET_PRESETS[0].items[0]?.instanceId ?? null
  );
  const [viewMode, setViewMode] = useState<ViewMode>('3d');
  const [orbitDeg, setOrbitDeg] = useState<number>(32);
  const [zoom, setZoom] = useState<number>(1.0);
  const [draggingId, setDraggingId] = useState<string | null>(null);
  const [bundleAddedBanner, setBundleAddedBanner] = useState<boolean>(false);
  const [isAddingBundle, setIsAddingBundle] = useState<boolean>(false);
  const [cameraActive, setCameraActive] = useState<boolean>(false);
  const [cameraError, setCameraError] = useState<boolean>(false);

  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const videoRef = useRef<HTMLVideoElement | null>(null);

  // Load presets from backend (falls back to DEFAULT_ROOM_SET_PRESETS)
  useEffect(() => {
    let mounted = true;
    storefrontApi.getArRoomSetPresets().then((loaded) => {
      if (mounted && loaded.length > 0) {
        setPresets(loaded);
      }
    });
    return () => {
      mounted = false;
    };
  }, []);

  // Optional preload from ProductDetail ArRoomPreviewModal query params
  useEffect(() => {
    const productName = searchParams.get('productName');
    if (!productName) return;
    const widthCm = Math.max(40, Number(searchParams.get('widthCm')) || 180);
    const depthCm = Math.max(40, Number(searchParams.get('depthCm')) || 85);
    const heightCm = Math.max(30, Number(searchParams.get('heightCm')) || 80);
    const unitPrice = Math.max(100000, Number(searchParams.get('price')) || 3500000);
    const furnitureType = searchParams.get('furnitureType') || 'SOFA';
    const productId = searchParams.get('productId') || 'prod-custom';
    const variantId = searchParams.get('variantId') || 'var-custom';

    const customItem: StagedFurnitureItem = {
      instanceId: 'staged-linked-1',
      productId,
      variantId,
      name: productName,
      furnitureType,
      widthCm,
      depthCm,
      heightCm,
      xCm: 200,
      zCm: 80,
      rotationDeg: 0,
      colorHex: '#374151',
      colorName: 'Charcoal Grey',
      unitPrice,
    };

    setItems((prev) => {
      if (prev.some((p) => p.instanceId === 'staged-linked-1')) return prev;
      const complementary = prev.slice(1);
      return [customItem, ...complementary];
    });
    setSelectedId('staged-linked-1');
  }, [searchParams]);

  // Real-time spatial collision & bundle evaluation
  const evaluation = useMemo(
    () => evaluateRoomStaging(roomWidthCm, roomDepthCm, items, 30),
    [roomWidthCm, roomDepthCm, items]
  );

  const collidingIds = useMemo(() => {
    const set = new Set<string>();
    for (const c of evaluation.collisions) {
      set.add(c.itemAInstanceId);
      set.add(c.itemBInstanceId);
    }
    for (const b of evaluation.boundaryViolations) {
      set.add(b.instanceId);
    }
    return set;
  }, [evaluation]);

  const selectedItem = useMemo(
    () => items.find((it) => it.instanceId === selectedId) ?? null,
    [items, selectedId]
  );

  const applyPreset = (preset: RoomSetPreset) => {
    setActivePresetCode(preset.presetCode);
    setRoomWidthCm(preset.recommendedRoomWidthCm);
    setRoomDepthCm(preset.recommendedRoomDepthCm);
    const cloned = preset.items.map((it) => ({ ...it }));
    setItems(cloned);
    setSelectedId(cloned[0]?.instanceId ?? null);
    setBundleAddedBanner(false);
  };

  const addCatalogItem = (tpl: FurnitureCatalogTemplate) => {
    const id = `${tpl.templateId}-${Date.now().toString(36).slice(-4)}`;
    const nextItem: StagedFurnitureItem = {
      instanceId: id,
      productId: tpl.productId,
      variantId: tpl.variantId,
      name: tpl.name,
      furnitureType: tpl.furnitureType,
      widthCm: tpl.widthCm,
      depthCm: tpl.depthCm,
      heightCm: tpl.heightCm,
      xCm: Math.round(roomWidthCm / 2),
      zCm: Math.round(roomDepthCm / 2),
      rotationDeg: 0,
      colorHex: tpl.colorHex,
      colorName: tpl.colorName,
      unitPrice: tpl.unitPrice,
    };
    setItems((prev) => [...prev, nextItem]);
    setSelectedId(id);
    setBundleAddedBanner(false);
  };

  const updateItem = (instanceId: string, patch: Partial<StagedFurnitureItem>) => {
    setItems((prev) => prev.map((it) => (it.instanceId === instanceId ? { ...it, ...patch } : it)));
    setBundleAddedBanner(false);
  };

  const removeItem = (instanceId: string) => {
    setItems((prev) => {
      const next = prev.filter((it) => it.instanceId !== instanceId);
      if (selectedId === instanceId) {
        setSelectedId(next[0]?.instanceId ?? null);
      }
      return next;
    });
    setBundleAddedBanner(false);
  };

  const handleAutoArrange = () => {
    setItems((prev) => autoArrangeRoomItems(prev, roomWidthCm, roomDepthCm, 40));
  };

  const handleAddBundleToCart = async () => {
    if (items.length === 0 || isAddingBundle) return;
    setIsAddingBundle(true);
    try {
      for (const item of items) {
        await addToCart(item.variantId, 1, {
          id: item.productId,
          name: item.name,
          minPrice: item.unitPrice,
          maxPrice: item.unitPrice,
          primaryImageUrl: 'https://images.unsplash.com/photo-1555041469-a586c61ea9bc?auto=format&fit=crop&w=400&q=80',
          commercialAvailability: 'IN_STOCK',
        });
      }
      setBundleAddedBanner(true);
    } finally {
      setIsAddingBundle(false);
    }
  };

  // AR Camera lifecycle
  const startCamera = async () => {
    setCameraError(false);
    try {
      if (typeof navigator !== 'undefined' && navigator.mediaDevices?.getUserMedia) {
        const stream = await navigator.mediaDevices.getUserMedia({
          video: { facingMode: 'environment' },
        });
        if (videoRef.current) {
          videoRef.current.srcObject = stream;
          await videoRef.current.play();
        }
        setCameraActive(true);
      } else {
        setCameraError(true);
      }
    } catch {
      setCameraError(true);
    }
  };

  useEffect(() => {
    return () => {
      if (videoRef.current?.srcObject) {
        const stream = videoRef.current.srcObject as MediaStream;
        stream.getTracks().forEach((tr) => tr.stop());
      }
    };
  }, []);

  // Unified 3D Isometric & 2D Floor Plan Canvas Renderer
  useEffect(() => {
    if (viewMode === 'ar' || !canvasRef.current) return;
    const canvas = canvasRef.current;
    let ctx: CanvasRenderingContext2D | null = null;
    try {
      ctx = canvas.getContext('2d');
    } catch {
      return;
    }
    if (!ctx) return;

    const cw = canvas.width;
    const ch = canvas.height;
    ctx.clearRect(0, 0, cw, ch);

    if (viewMode === '2d') {
      // 2D Top-Down Floor Plan
      ctx.fillStyle = '#f8fafc';
      ctx.fillRect(0, 0, cw, ch);

      const pad = 42;
      const scale = Math.min((cw - pad * 2) / roomWidthCm, (ch - pad * 2) / roomDepthCm);
      const offsetX = (cw - roomWidthCm * scale) / 2;
      const offsetZ = (ch - roomDepthCm * scale) / 2;

      // Room Floor Background
      ctx.fillStyle = '#ffffff';
      ctx.fillRect(offsetX, offsetZ, roomWidthCm * scale, roomDepthCm * scale);

      // 50cm Grid Lines
      ctx.strokeStyle = '#e2e8f0';
      ctx.lineWidth = 1;
      for (let gx = 0; gx <= roomWidthCm; gx += 50) {
        ctx.beginPath();
        ctx.moveTo(offsetX + gx * scale, offsetZ);
        ctx.lineTo(offsetX + gx * scale, offsetZ + roomDepthCm * scale);
        ctx.stroke();
      }
      for (let gz = 0; gz <= roomDepthCm; gz += 50) {
        ctx.beginPath();
        ctx.moveTo(offsetX, offsetZ + gz * scale);
        ctx.lineTo(offsetX + roomWidthCm * scale, offsetZ + gz * scale);
        ctx.stroke();
      }

      // Room Walls Border
      ctx.strokeStyle = '#334155';
      ctx.lineWidth = 3;
      ctx.strokeRect(offsetX, offsetZ, roomWidthCm * scale, roomDepthCm * scale);

      // Draw each furniture item footprint
      for (const item of items) {
        const box = getItemBoundingBox(item);
        const rx = offsetX + box.minX * scale;
        const rz = offsetZ + box.minZ * scale;
        const rw = box.effectiveWidthCm * scale;
        const rd = box.effectiveDepthCm * scale;
        const isSelected = item.instanceId === selectedId;
        const hasIssue = collidingIds.has(item.instanceId);

        ctx.fillStyle = hasIssue ? 'rgba(225, 29, 72, 0.28)' : `${item.colorHex}cc`;
        ctx.fillRect(rx, rz, rw, rd);

        ctx.strokeStyle = hasIssue ? '#e11d48' : isSelected ? '#0284c7' : '#1e293b';
        ctx.lineWidth = isSelected || hasIssue ? 2.5 : 1.2;
        ctx.strokeRect(rx, rz, rw, rd);

        ctx.fillStyle = hasIssue ? '#881337' : '#ffffff';
        ctx.font = 'bold 11px sans-serif';
        ctx.textAlign = 'center';
        ctx.fillText(item.name.slice(0, 18), rx + rw / 2, rz + rd / 2 - 2);
        ctx.font = '10px sans-serif';
        ctx.fillText(`${Math.round(box.effectiveWidthCm)}×${Math.round(box.effectiveDepthCm)} cm`, rx + rw / 2, rz + rd / 2 + 12);
      }

      // Highlight exact collision overlap rectangles
      for (const col of evaluation.collisions) {
        const itemA = items.find((i) => i.instanceId === col.itemAInstanceId);
        const itemB = items.find((i) => i.instanceId === col.itemBInstanceId);
        if (!itemA || !itemB) continue;
        const boxA = getItemBoundingBox(itemA);
        const boxB = getItemBoundingBox(itemB);
        const ox1 = Math.max(boxA.minX, boxB.minX);
        const ox2 = Math.min(boxA.maxX, boxB.maxX);
        const oz1 = Math.max(boxA.minZ, boxB.minZ);
        const oz2 = Math.min(boxA.maxZ, boxB.maxZ);
        if (ox2 > ox1 && oz2 > oz1) {
          ctx.fillStyle = 'rgba(225, 29, 72, 0.55)';
          ctx.fillRect(offsetX + ox1 * scale, offsetZ + oz1 * scale, (ox2 - ox1) * scale, (oz2 - oz1) * scale);
        }
      }
      return;
    }

    // 3D Isometric Unified Multi-Item Room Scene
    const bgGrad = ctx.createLinearGradient(0, 0, 0, ch);
    bgGrad.addColorStop(0, '#f1f5f9');
    bgGrad.addColorStop(0.65, '#e2e8f0');
    bgGrad.addColorStop(1, '#cbd5e1');
    ctx.fillStyle = bgGrad;
    ctx.fillRect(0, 0, cw, ch);

    const rad = (orbitDeg * Math.PI) / 180;
    const cosA = Math.cos(rad);
    const sinA = Math.sin(rad);
    const baseScale = Math.min(cw / (roomWidthCm * 1.45), ch / (roomDepthCm * 1.65)) * zoom;
    const originX = cw / 2;
    const originY = ch / 2 + 45;

    const project = (wx: number, wy: number, wz: number) => {
      const cx = wx - roomWidthCm / 2;
      const cz = wz - roomDepthCm / 2;
      const rx = cx * cosA - cz * sinA;
      const rz = cx * sinA + cz * cosA;
      return {
        x: originX + rx * baseScale,
        y: originY + rz * baseScale * 0.52 - wy * baseScale * 0.85,
        depth: rz,
      };
    };

    // Draw Room Floor Polygon
    const f0 = project(0, 0, 0);
    const f1 = project(roomWidthCm, 0, 0);
    const f2 = project(roomWidthCm, 0, roomDepthCm);
    const f3 = project(0, 0, roomDepthCm);

    ctx.beginPath();
    ctx.moveTo(f0.x, f0.y);
    ctx.lineTo(f1.x, f1.y);
    ctx.lineTo(f2.x, f2.y);
    ctx.lineTo(f3.x, f3.y);
    ctx.closePath();
    ctx.fillStyle = '#f8fafc';
    ctx.fill();
    ctx.strokeStyle = '#64748b';
    ctx.lineWidth = 2;
    ctx.stroke();

    // Floor Grid (50cm)
    ctx.strokeStyle = 'rgba(148, 163, 184, 0.35)';
    ctx.lineWidth = 1;
    for (let gx = 50; gx < roomWidthCm; gx += 50) {
      const a = project(gx, 0, 0);
      const b = project(gx, 0, roomDepthCm);
      ctx.beginPath();
      ctx.moveTo(a.x, a.y);
      ctx.lineTo(b.x, b.y);
      ctx.stroke();
    }
    for (let gz = 50; gz < roomDepthCm; gz += 50) {
      const a = project(0, 0, gz);
      const b = project(roomWidthCm, 0, gz);
      ctx.beginPath();
      ctx.moveTo(a.x, a.y);
      ctx.lineTo(b.x, b.y);
      ctx.stroke();
    }

    // Back Wall Silhouette
    const wallH = 140;
    const w0 = project(0, wallH, 0);
    const w1 = project(roomWidthCm, wallH, 0);
    ctx.beginPath();
    ctx.moveTo(f0.x, f0.y);
    ctx.lineTo(f1.x, f1.y);
    ctx.lineTo(w1.x, w1.y);
    ctx.lineTo(w0.x, w0.y);
    ctx.closePath();
    ctx.fillStyle = 'rgba(226, 232, 240, 0.72)';
    ctx.fill();
    ctx.strokeStyle = '#cbd5e1';
    ctx.stroke();

    const drawPrism = (
      x1: number,
      x2: number,
      y1: number,
      y2: number,
      z1: number,
      z2: number,
      color: string,
      outlineColor: string
    ) => {
      const b0 = project(x1, y1, z1);
      const b1 = project(x2, y1, z1);
      const b2 = project(x2, y1, z2);
      const b3 = project(x1, y1, z2);
      const t0 = project(x1, y2, z1);
      const t1 = project(x2, y2, z1);
      const t2 = project(x2, y2, z2);
      const t3 = project(x1, y2, z2);

      // Front face (z2)
      ctx!.beginPath();
      ctx!.moveTo(b3.x, b3.y);
      ctx!.lineTo(b2.x, b2.y);
      ctx!.lineTo(t2.x, t2.y);
      ctx!.lineTo(t3.x, t3.y);
      ctx!.closePath();
      ctx!.fillStyle = color;
      ctx!.fill();
      ctx!.strokeStyle = outlineColor;
      ctx!.stroke();

      // Right side face (x2)
      ctx!.beginPath();
      ctx!.moveTo(b1.x, b1.y);
      ctx!.lineTo(b2.x, b2.y);
      ctx!.lineTo(t2.x, t2.y);
      ctx!.lineTo(t1.x, t1.y);
      ctx!.closePath();
      ctx!.fillStyle = shadeHex(color, -18);
      ctx!.fill();
      ctx!.stroke();

      // Top face (y2)
      ctx!.beginPath();
      ctx!.moveTo(t0.x, t0.y);
      ctx!.lineTo(t1.x, t1.y);
      ctx!.lineTo(t2.x, t2.y);
      ctx!.lineTo(t3.x, t3.y);
      ctx!.closePath();
      ctx!.fillStyle = shadeHex(color, 18);
      ctx!.fill();
      ctx!.stroke();
    };

    // Painter's algorithm: sort furniture items back-to-front by projected depth
    const sorted = [...items].sort((a, b) => {
      const pa = project(a.xCm, 0, a.zCm).depth;
      const pb = project(b.xCm, 0, b.zCm).depth;
      return pa - pb;
    });

    for (const item of sorted) {
      const box = getItemBoundingBox(item);
      const hasIssue = collidingIds.has(item.instanceId);
      const isSelected = item.instanceId === selectedId;
      const fill = hasIssue ? '#e11d48' : item.colorHex;
      const outline = hasIssue ? '#881337' : isSelected ? '#0284c7' : 'rgba(15,23,42,0.28)';
      ctx.lineWidth = isSelected || hasIssue ? 2 : 1;

      if (item.furnitureType === 'SOFA' || item.furnitureType === 'ARMCHAIR') {
        // Seat + Backrest
        drawPrism(box.minX, box.maxX, 0, item.heightCm * 0.5, box.minZ, box.maxZ, fill, outline);
        drawPrism(
          box.minX,
          box.maxX,
          item.heightCm * 0.5,
          item.heightCm,
          box.minZ,
          box.minZ + box.effectiveDepthCm * 0.3,
          shadeHex(fill, -10),
          outline
        );
      } else if (item.furnitureType === 'COFFEE_TABLE' || item.furnitureType === 'DINING_SET') {
        // Legs + Tabletop
        drawPrism(box.minX + 6, box.maxX - 6, 0, item.heightCm * 0.72, box.minZ + 6, box.maxZ - 6, '#475569', outline);
        drawPrism(box.minX, box.maxX, item.heightCm * 0.72, item.heightCm, box.minZ, box.maxZ, fill, outline);
      } else {
        // Credenza / Wardrobe / Cabinet solid body
        drawPrism(box.minX, box.maxX, 0, item.heightCm, box.minZ, box.maxZ, fill, outline);
      }

      // Label above item
      const labelPos = project(item.xCm, item.heightCm + 18, item.zCm);
      ctx.fillStyle = hasIssue ? '#be123c' : '#0f172a';
      ctx.font = 'bold 11px sans-serif';
      ctx.textAlign = 'center';
      ctx.fillText(item.name.slice(0, 20), labelPos.x, labelPos.y);
    }
  }, [items, roomWidthCm, roomDepthCm, viewMode, orbitDeg, zoom, selectedId, collidingIds, evaluation]);

  // 2D Floor Plan Pointer Dragging
  const getRoomCoordsFromPointer = (e: React.MouseEvent<HTMLCanvasElement>) => {
    const canvas = canvasRef.current;
    if (!canvas) return null;
    const rect = canvas.getBoundingClientRect();
    const px = ((e.clientX - rect.left) / rect.width) * canvas.width;
    const py = ((e.clientY - rect.top) / rect.height) * canvas.height;
    const pad = 42;
    const scale = Math.min((canvas.width - pad * 2) / roomWidthCm, (canvas.height - pad * 2) / roomDepthCm);
    const offsetX = (canvas.width - roomWidthCm * scale) / 2;
    const offsetZ = (canvas.height - roomDepthCm * scale) / 2;
    return {
      xCm: (px - offsetX) / scale,
      zCm: (py - offsetZ) / scale,
    };
  };

  const handleCanvasMouseDown = (e: React.MouseEvent<HTMLCanvasElement>) => {
    if (viewMode !== '2d') return;
    const pos = getRoomCoordsFromPointer(e);
    if (!pos) return;
    const hit = [...items].reverse().find((it) => {
      const b = getItemBoundingBox(it);
      return pos.xCm >= b.minX && pos.xCm <= b.maxX && pos.zCm >= b.minZ && pos.zCm <= b.maxZ;
    });
    if (hit) {
      setSelectedId(hit.instanceId);
      setDraggingId(hit.instanceId);
    }
  };

  const handleCanvasMouseMove = (e: React.MouseEvent<HTMLCanvasElement>) => {
    if (viewMode !== '2d' || !draggingId) return;
    const pos = getRoomCoordsFromPointer(e);
    if (!pos) return;
    updateItem(draggingId, {
      xCm: Math.round(pos.xCm),
      zCm: Math.round(pos.zCm),
    });
  };

  const handleCanvasMouseUp = () => {
    setDraggingId(null);
  };

  return (
    <div className="container-custom py-8 space-y-6">
      {/* Header */}
      <div className="flex flex-col md:flex-row md:items-center md:justify-between gap-4">
        <div>
          <div className="inline-flex items-center gap-2 rounded-full bg-indigo-50 px-3 py-1 text-xs font-bold text-indigo-700 mb-2">
            <Layers className="w-3.5 h-3.5" />
            <span>{t('Studio Penataan Ruangan 3D & AR Multi-Item')}</span>
          </div>
          <h1 className="text-2xl sm:text-3xl font-extrabold text-slate-900 tracking-tight">
            {t('Susun Paket Ruang Tamu & Cek Tabrakan')}
          </h1>
          <p className="text-sm text-slate-600 mt-1">
            {t('Tempatkan beberapa furnitur sekaligus dalam satu ruangan 3D/AR dengan deteksi tumpukan (collision) real-time dan diskon paket set.')}
          </p>
        </div>

        <Link
          to="/products"
          className="inline-flex items-center justify-center rounded-xl border border-slate-200 bg-white px-4 py-2.5 text-xs font-bold text-slate-700 hover:bg-slate-50"
        >
          {t('Kembali ke Katalog')}
        </Link>
      </div>

      {/* Curated Living Room Set Presets */}
      <div className="grid grid-cols-1 md:grid-cols-3 gap-3">
        {presets.map((preset) => {
          const isActive = activePresetCode === preset.presetCode;
          return (
            <button
              key={preset.presetCode}
              type="button"
              onClick={() => applyPreset(preset)}
              className={`text-left rounded-2xl border p-4 transition ${
                isActive
                  ? 'border-indigo-500 bg-indigo-50/70 shadow-sm'
                  : 'border-slate-200 bg-white hover:border-slate-300'
              }`}
            >
              <div className="flex items-center justify-between gap-2">
                <span className="text-xs font-extrabold text-slate-900">{preset.name}</span>
                <span className="rounded-full bg-emerald-100 px-2 py-0.5 text-[10px] font-bold text-emerald-700">
                  {`-${preset.bundleDiscountPercent}%`}
                </span>
              </div>
              <p className="text-[11px] text-slate-500 mt-1 line-clamp-2">{preset.description}</p>
              <div className="mt-2.5 flex items-center justify-between text-xs">
                <span className="text-slate-500">
                  {`${preset.recommendedRoomWidthCm}×${preset.recommendedRoomDepthCm} cm`}
                </span>
                <span className="font-extrabold text-indigo-700">{formatCurrency(preset.bundlePrice)}</span>
              </div>
            </button>
          );
        })}
      </div>

      {/* Main Studio Grid */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
        {/* Left: Unified 3D / 2D / AR Viewport */}
        <div className="lg:col-span-8 space-y-4">
          <div className="rounded-2xl border border-slate-200 bg-white overflow-hidden shadow-sm">
            {/* Viewport Toolbar */}
            <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-100 px-4 py-3 bg-slate-50">
              <div className="flex items-center gap-1.5">
                <button
                  type="button"
                  onClick={() => setViewMode('3d')}
                  className={`inline-flex items-center gap-1.5 rounded-xl px-3 py-1.5 text-xs font-bold transition ${
                    viewMode === '3d' ? 'bg-slate-900 text-white' : 'bg-white text-slate-600 border border-slate-200'
                  }`}
                >
                  <Box className="w-3.5 h-3.5" />
                  <span>{t('Tampilan 3D')}</span>
                </button>
                <button
                  type="button"
                  onClick={() => setViewMode('2d')}
                  className={`inline-flex items-center gap-1.5 rounded-xl px-3 py-1.5 text-xs font-bold transition ${
                    viewMode === '2d' ? 'bg-slate-900 text-white' : 'bg-white text-slate-600 border border-slate-200'
                  }`}
                >
                  <Grid className="w-3.5 h-3.5" />
                  <span>{t('Denah 2D (Geser)')}</span>
                </button>
                <button
                  type="button"
                  onClick={() => setViewMode('ar')}
                  className={`inline-flex items-center gap-1.5 rounded-xl px-3 py-1.5 text-xs font-bold transition ${
                    viewMode === 'ar' ? 'bg-slate-900 text-white' : 'bg-white text-slate-600 border border-slate-200'
                  }`}
                >
                  <Camera className="w-3.5 h-3.5" />
                  <span>{t('Kamera AR')}</span>
                </button>
              </div>

              {viewMode === '3d' && (
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    aria-label={t('Putar Sudut 3D')}
                    onClick={() => setOrbitDeg((d) => (d + 15) % 360)}
                    className="rounded-lg border border-slate-200 bg-white px-2.5 py-1 text-xs font-semibold text-slate-700 hover:bg-slate-100"
                  >
                    <RotateCw className="w-3.5 h-3.5 inline mr-1" />
                    {`${orbitDeg}°`}
                  </button>
                  <button
                    type="button"
                    aria-label={t('Perbesar')}
                    onClick={() => setZoom((z) => Math.min(1.6, Number((z + 0.1).toFixed(1))))}
                    className="rounded-lg border border-slate-200 bg-white p-1.5 text-slate-700 hover:bg-slate-100"
                  >
                    <ZoomIn className="w-3.5 h-3.5" />
                  </button>
                  <button
                    type="button"
                    aria-label={t('Perkecil')}
                    onClick={() => setZoom((z) => Math.max(0.6, Number((z - 0.1).toFixed(1))))}
                    className="rounded-lg border border-slate-200 bg-white p-1.5 text-slate-700 hover:bg-slate-100"
                  >
                    <ZoomOut className="w-3.5 h-3.5" />
                  </button>
                </div>
              )}
            </div>

            {/* Canvas or AR Camera */}
            <div className="relative bg-slate-100">
              {viewMode === 'ar' ? (
                <div className="relative h-[400px] flex flex-col items-center justify-center bg-slate-900 text-white overflow-hidden">
                  <video
                    ref={videoRef}
                    playsInline
                    muted
                    className={`absolute inset-0 w-full h-full object-cover ${cameraActive ? 'opacity-100' : 'opacity-0'}`}
                  />
                  <div className="relative z-10 text-center p-6 max-w-md space-y-3 bg-slate-900/70 rounded-2xl backdrop-blur-sm">
                    <Camera className="w-10 h-10 mx-auto text-emerald-400" />
                    <p className="text-sm font-bold">{t('Proyeksi AR Multi-Item di Ruangan Anda')}</p>
                    <p className="text-xs text-slate-300">
                      {`${items.length} ${t('item furnitur aktif')} • ${roomWidthCm}×${roomDepthCm} cm`}
                    </p>
                    {cameraError && (
                      <p className="text-xs text-amber-300">
                        {t('Kamera tidak tersedia di perangkat ini. Gunakan tampilan 3D atau Denah 2D.')}
                      </p>
                    )}
                    <button
                      type="button"
                      onClick={startCamera}
                      className="rounded-xl bg-emerald-500 hover:bg-emerald-600 px-4 py-2 text-xs font-bold text-white"
                    >
                      {t('Aktifkan Kamera AR')}
                    </button>
                  </div>
                </div>
              ) : (
                <canvas
                  ref={canvasRef}
                  width={760}
                  height={420}
                  onMouseDown={handleCanvasMouseDown}
                  onMouseMove={handleCanvasMouseMove}
                  onMouseUp={handleCanvasMouseUp}
                  onMouseLeave={handleCanvasMouseUp}
                  className={`w-full h-[380px] sm:h-[420px] block ${viewMode === '2d' ? 'cursor-grab active:cursor-grabbing' : ''}`}
                />
              )}

              {/* Live Collision Status Pill */}
              <div className="absolute top-3 left-3 flex items-center gap-2">
                {evaluation.status === 'COLLISION' ? (
                  <span
                    role="alert"
                    className="inline-flex items-center gap-1.5 rounded-full bg-rose-600 px-3 py-1 text-xs font-bold text-white shadow"
                  >
                    <AlertTriangle className="w-3.5 h-3.5" />
                    <span>{t('Terdeteksi Tabrakan Furnitur')}</span>
                  </span>
                ) : evaluation.status === 'OUT_OF_BOUNDS' ? (
                  <span
                    role="alert"
                    className="inline-flex items-center gap-1.5 rounded-full bg-amber-600 px-3 py-1 text-xs font-bold text-white shadow"
                  >
                    <AlertTriangle className="w-3.5 h-3.5" />
                    <span>{t('Melebihi Batas Dinding Ruangan')}</span>
                  </span>
                ) : evaluation.status === 'TIGHT' ? (
                  <span className="inline-flex items-center gap-1.5 rounded-full bg-amber-500 px-3 py-1 text-xs font-bold text-white shadow">
                    <AlertTriangle className="w-3.5 h-3.5" />
                    <span>{t('Sirkulasi Jalan Cukup Sempit')}</span>
                  </span>
                ) : (
                  <span className="inline-flex items-center gap-1.5 rounded-full bg-emerald-600 px-3 py-1 text-xs font-bold text-white shadow">
                    <CheckCircle2 className="w-3.5 h-3.5" />
                    <span>{t('Tata Letak Optimal & Bebas Tabrakan')}</span>
                  </span>
                )}
              </div>
            </div>

            {/* Collision / Boundary Details & Auto-Arrange Bar */}
            {(evaluation.collisions.length > 0 || evaluation.boundaryViolations.length > 0) && (
              <div className="border-t border-rose-200 bg-rose-50 px-4 py-3 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                <div className="space-y-1 text-xs text-rose-800">
                  {evaluation.collisions.map((c) => (
                    <p key={`${c.itemAInstanceId}-${c.itemBInstanceId}`} className="font-semibold">
                      {`${c.itemAName} ↔ ${c.itemBName}: ${t('tumpang tindih')} ${c.overlapWidthCm}×${c.overlapDepthCm} cm`}
                    </p>
                  ))}
                  {evaluation.boundaryViolations.map((b) => (
                    <p key={b.instanceId} className="font-semibold">
                      {`${b.itemName}: ${t('keluar batas dinding ruangan')}`}
                    </p>
                  ))}
                </div>
                <button
                  type="button"
                  onClick={handleAutoArrange}
                  className="inline-flex items-center justify-center gap-1.5 rounded-xl bg-rose-600 hover:bg-rose-700 px-3.5 py-2 text-xs font-bold text-white shrink-0"
                >
                  <Wand2 className="w-3.5 h-3.5" />
                  <span>{t('Atur Otomatis (Bebas Tabrakan)')}</span>
                </button>
              </div>
            )}

            {/* Room Metrics Footer */}
            <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 border-t border-slate-100 bg-white px-4 py-3 text-xs">
              <div>
                <label htmlFor="staging-room-width" className="text-[11px] font-bold text-slate-500 block">
                  {t('Lebar Ruangan (cm)')}
                </label>
                <input
                  id="staging-room-width"
                  type="number"
                  min={150}
                  max={1000}
                  value={roomWidthCm}
                  onChange={(e) => setRoomWidthCm(Math.max(150, Number(e.target.value) || 150))}
                  className="mt-1 w-full rounded-lg border border-slate-200 px-2.5 py-1.5 text-xs font-bold text-slate-800"
                />
              </div>
              <div>
                <label htmlFor="staging-room-depth" className="text-[11px] font-bold text-slate-500 block">
                  {t('Panjang Ruangan (cm)')}
                </label>
                <input
                  id="staging-room-depth"
                  type="number"
                  min={150}
                  max={1000}
                  value={roomDepthCm}
                  onChange={(e) => setRoomDepthCm(Math.max(150, Number(e.target.value) || 150))}
                  className="mt-1 w-full rounded-lg border border-slate-200 px-2.5 py-1.5 text-xs font-bold text-slate-800"
                />
              </div>
              <div className="flex flex-col justify-center">
                <span className="text-[11px] text-slate-500">{t('Luas Ruangan')}</span>
                <span className="text-sm font-extrabold text-slate-900">{`${evaluation.roomAreaM2} m²`}</span>
              </div>
              <div className="flex flex-col justify-center">
                <span className="text-[11px] text-slate-500">{t('Kepadatan Lantai')}</span>
                <span className="text-sm font-extrabold text-indigo-700">{`${evaluation.floorCoveragePercent}%`}</span>
              </div>
            </div>
          </div>

          {/* Add More Furniture Pieces */}
          <div className="rounded-2xl border border-slate-200 bg-white p-4 space-y-3">
            <div className="flex items-center justify-between">
              <h2 className="text-sm font-extrabold text-slate-900">{t('Tambah Furnitur ke Ruangan')}</h2>
              <button
                type="button"
                onClick={handleAutoArrange}
                className="inline-flex items-center gap-1 text-xs font-bold text-indigo-600 hover:text-indigo-700"
              >
                <Wand2 className="w-3.5 h-3.5" />
                <span>{t('Rapikan Tata Letak')}</span>
              </button>
            </div>
            <div className="grid grid-cols-1 sm:grid-cols-2 md:grid-cols-3 gap-2.5">
              {STAGING_FURNITURE_CATALOG.map((tpl) => (
                <button
                  key={tpl.templateId}
                  type="button"
                  onClick={() => addCatalogItem(tpl)}
                  className="flex items-center justify-between gap-2 rounded-xl border border-slate-200 p-2.5 text-left hover:border-indigo-400 hover:bg-indigo-50/40 transition"
                >
                  <div className="min-w-0">
                    <p className="text-xs font-bold text-slate-800 truncate">{tpl.name}</p>
                    <p className="text-[10px] text-slate-500">
                      {`${tpl.widthCm}×${tpl.depthCm}×${tpl.heightCm} cm • ${formatCurrency(tpl.unitPrice)}`}
                    </p>
                  </div>
                  <Plus className="w-4 h-4 text-indigo-600 shrink-0" />
                </button>
              ))}
            </div>
          </div>
        </div>

        {/* Right: Staged Items Inspector & Living Room Set Bundle Summary */}
        <div className="lg:col-span-4 space-y-4">
          {/* Staged Items List */}
          <div className="rounded-2xl border border-slate-200 bg-white p-4 space-y-3">
            <div className="flex items-center justify-between">
              <h2 className="text-sm font-extrabold text-slate-900">
                {`${t('Furnitur di Ruangan')} (${items.length})`}
              </h2>
            </div>

            {items.length === 0 ? (
              <p className="text-xs text-slate-500 py-4 text-center">
                {t('Belum ada furnitur. Pilih preset atau tambah item di bawah.')}
              </p>
            ) : (
              <div className="space-y-2 max-h-56 overflow-y-auto pr-1">
                {items.map((item) => {
                  const isSelected = item.instanceId === selectedId;
                  const hasIssue = collidingIds.has(item.instanceId);
                  return (
                    <div
                      key={item.instanceId}
                      onClick={() => setSelectedId(item.instanceId)}
                      className={`cursor-pointer rounded-xl border p-2.5 flex items-center justify-between gap-2 transition ${
                        hasIssue
                          ? 'border-rose-300 bg-rose-50'
                          : isSelected
                          ? 'border-indigo-500 bg-indigo-50/60'
                          : 'border-slate-200 hover:bg-slate-50'
                      }`}
                    >
                      <div className="flex items-center gap-2.5 min-w-0">
                        <span
                          className="w-4 h-4 rounded-full border border-slate-300 shrink-0"
                          style={{ backgroundColor: item.colorHex }}
                        />
                        <div className="min-w-0">
                          <p className="text-xs font-bold text-slate-800 truncate">{item.name}</p>
                          <p className="text-[10px] text-slate-500">
                            {`${item.widthCm}×${item.depthCm} cm • ${item.rotationDeg}° • ${formatCurrency(item.unitPrice)}`}
                          </p>
                        </div>
                      </div>
                      <button
                        type="button"
                        aria-label={t('Hapus item')}
                        onClick={(e) => {
                          e.stopPropagation();
                          removeItem(item.instanceId);
                        }}
                        className="rounded-lg p-1.5 text-slate-400 hover:text-rose-600 hover:bg-rose-100"
                      >
                        <Trash2 className="w-3.5 h-3.5" />
                      </button>
                    </div>
                  );
                })}
              </div>
            )}

            {/* Selected Item Position, Rotation & Color Controls */}
            {selectedItem && (
              <div className="border-t border-slate-100 pt-3 space-y-3">
                <div className="flex items-center justify-between">
                  <span className="text-xs font-extrabold text-slate-800 truncate">{selectedItem.name}</span>
                  <button
                    type="button"
                    onClick={() =>
                      updateItem(selectedItem.instanceId, {
                        rotationDeg: (selectedItem.rotationDeg + 90) % 360,
                      })
                    }
                    className="inline-flex items-center gap-1 rounded-lg border border-slate-200 px-2.5 py-1 text-[11px] font-bold text-slate-700 hover:bg-slate-50"
                  >
                    <RotateCw className="w-3 h-3" />
                    <span>{t('Putar 90°')}</span>
                  </button>
                </div>

                <div className="grid grid-cols-2 gap-2">
                  <div>
                    <label htmlFor="item-pos-x" className="text-[10px] font-bold text-slate-500 block">
                      {t('Posisi X (cm)')}
                    </label>
                    <input
                      id="item-pos-x"
                      type="number"
                      value={selectedItem.xCm}
                      onChange={(e) =>
                        updateItem(selectedItem.instanceId, { xCm: Number(e.target.value) || 0 })
                      }
                      className="mt-0.5 w-full rounded-lg border border-slate-200 px-2 py-1 text-xs font-bold"
                    />
                  </div>
                  <div>
                    <label htmlFor="item-pos-z" className="text-[10px] font-bold text-slate-500 block">
                      {t('Posisi Z (cm)')}
                    </label>
                    <input
                      id="item-pos-z"
                      type="number"
                      value={selectedItem.zCm}
                      onChange={(e) =>
                        updateItem(selectedItem.instanceId, { zCm: Number(e.target.value) || 0 })
                      }
                      className="mt-0.5 w-full rounded-lg border border-slate-200 px-2 py-1 text-xs font-bold"
                    />
                  </div>
                </div>

                <div>
                  <span className="text-[10px] font-bold text-slate-500 block mb-1.5">
                    {t('Warna & Finishing')}
                  </span>
                  <div className="flex flex-wrap gap-1.5">
                    {STAGING_COLOR_SWATCHES.map((sw) => (
                      <button
                        key={sw.name}
                        type="button"
                        title={sw.name}
                        onClick={() =>
                          updateItem(selectedItem.instanceId, {
                            colorHex: sw.hex,
                            colorName: sw.name,
                          })
                        }
                        className={`w-6 h-6 rounded-full border-2 transition ${
                          selectedItem.colorHex === sw.hex ? 'border-indigo-600 scale-110' : 'border-slate-200'
                        }`}
                        style={{ backgroundColor: sw.hex }}
                      />
                    ))}
                  </div>
                </div>
              </div>
            )}
          </div>

          {/* Living Room Set Bundle Pricing Card */}
          <div className="rounded-2xl border border-indigo-200 bg-gradient-to-br from-indigo-50 via-white to-sky-50 p-5 space-y-3 shadow-sm">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <Sparkles className="w-4 h-4 text-indigo-600" />
                <h2 className="text-sm font-extrabold text-slate-900">{t('Ringkasan Paket Ruangan')}</h2>
              </div>
              {evaluation.bundlePricing.bundleDiscountPercent > 0 && (
                <span className="rounded-full bg-emerald-600 px-2.5 py-0.5 text-[10px] font-bold text-white">
                  {`${t('Hemat')} ${evaluation.bundlePricing.bundleDiscountPercent}%`}
                </span>
              )}
            </div>

            <div className="space-y-1.5 text-xs">
              <div className="flex justify-between text-slate-600">
                <span>{t('Subtotal Harga Normal')}</span>
                <span className="font-semibold">{formatCurrency(evaluation.bundlePricing.subtotal)}</span>
              </div>
              <div className="flex justify-between text-emerald-700">
                <span>{t('Diskon Bundling Set')}</span>
                <span className="font-bold">
                  {`-${formatCurrency(evaluation.bundlePricing.discountAmount)}`}
                </span>
              </div>
              <div className="border-t border-slate-200 pt-2 flex justify-between items-baseline">
                <span className="font-bold text-slate-900">{t('Estimasi Total Paket')}</span>
                <span className="text-lg font-extrabold text-indigo-700">
                  {formatCurrency(evaluation.bundlePricing.bundleTotal)}
                </span>
              </div>
            </div>

            {bundleAddedBanner && (
              <div className="rounded-xl bg-emerald-50 border border-emerald-200 px-3 py-2 text-xs font-semibold text-emerald-800 flex items-center gap-2">
                <CheckCircle2 className="w-4 h-4 text-emerald-600 shrink-0" />
                <span>{t('Seluruh furnitur paket berhasil ditambahkan ke keranjang!')}</span>
              </div>
            )}

            <button
              type="button"
              disabled={items.length === 0 || isAddingBundle}
              onClick={handleAddBundleToCart}
              className="w-full inline-flex items-center justify-center gap-2 rounded-xl bg-indigo-600 hover:bg-indigo-700 disabled:opacity-50 px-4 py-3 text-xs font-extrabold text-white shadow-md shadow-indigo-600/20 transition"
            >
              <ShoppingCart className="w-4 h-4" />
              <span>{t('Tambah Paket ke Keranjang')}</span>
            </button>
          </div>
        </div>
      </div>
    </div>
  );
};
