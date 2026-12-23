export interface ProductSummary {
  id: string;
  name: string;
  code: string;
  description: string;
  brandName: string;
  categoryName: string;
  minPrice: number;
  maxPrice: number;
  primaryImageUrl: string;
  commercialAvailability:
    | "IN_STOCK"
    | "AVAILABLE_PROCUREMENT_REQUIRED"
    | "PREORDER";
  leadTimeDays: number;
  inStockCount: number;
  originalMinPrice?: number;
  hasDiscount?: boolean;
  maxDiscountPercent?: number;
  discountLabel?: string;
  flashSale?: boolean;
  flashSaleEndsAt?: string | null;
  primaryVariantId?: string | null;
}

export interface Variant {
  id: string;
  name: string;
  sku: string;
  price: number;
  stockCount: number;
  commercialAvailability: string;
  leadTimeDays: number;
  attributes: Record<string, string>;
  originalPrice?: number;
  discountAmount?: number;
  discountPercent?: number;
  hasDiscount?: boolean;
  discountLabel?: string;
  flashSale?: boolean;
  flashSaleEndsAt?: string | null;
}

export interface ArColorVariant {
  name: string;
  hexCode: string;
  materialFinish: string;
}

export interface ArHotspot {
  title: string;
  description: string;
  relativeX: number;
  relativeY: number;
  relativeZ: number;
}

export interface ArModel {
  isSupported: boolean;
  furnitureType: string;
  modelGlbUrl: string;
  modelUsdzUrl: string;
  widthCm: number;
  depthCm: number;
  heightCm: number;
  defaultColor?: string;
  colorVariants: ArColorVariant[];
  hotspots: ArHotspot[];
  roomPlacement?: string;
  recommendedRoom?: string;
}

export interface ProductDetail extends ProductSummary {
  imageUrls: string[];
  totalStockCount: number;
  variants: Variant[];
  specifications: Record<string, string>;
  arModel?: ArModel;
}

export interface Category {
  id: string;
  name: string;
  code: string;
  description: string;
  imageUrl: string;
  productCount: number;
}

export interface Banner {
  id: string;
  title: string;
  subtitle: string;
  badgeText: string;
  imageUrl: string;
  targetUrl: string;
  ctaText: string;
}

export interface CartItem {
  itemId: string;
  variantId: string;
  productName: string;
  variantName: string;
  sku: string;
  unitPrice: number;
  quantity: number;
  subtotal: number;
  imageUrl: string;
  commercialAvailability: string;
  originalUnitPrice?: number;
  discountAmount?: number;
  hasDiscount?: boolean;
  discountLabel?: string;
  flashSale?: boolean;
  flashSaleEndsAt?: string | null;
}

export interface Cart {
  cartId: string;
  items: CartItem[];
  totalItemCount: number;
  subtotalAmount: number;
  totalDiscountAmount?: number;
  orderDiscountAmount?: number;
  orderDiscountLabel?: string | null;
  estimatedTax: number;
  totalAmount: number;
}

export interface PaymentMethod {
  id: string;
  code: string;
  name: string;
  category: string;
  description: string;
  icon: string;
  enabled: boolean;
  requiresApproval: boolean;
  displayOrder: number;
}

export interface PickupBranch {
  id: string;
  code: string;
  name: string;
  address: string;
  active: boolean;
}

export interface FulfillmentItem {
  productName: string;
  variantName: string;
  sku: string;
  quantity: number;
  isProcurementRequired: boolean;
  procurementStatus: string;
}

export interface FulfillmentGroupSummary {
  groupId: string;
  groupNumber: number;
  fulfillmentMethod: "DELIVERY" | "PICKUP";
  status: string;
  pickupStoreName?: string;
  estimatedDeliveryDate?: string;
  items: FulfillmentItem[];
}

export interface CheckoutResponse {
  orderId: string;
  orderNumber: string;
  orderStatus: string;
  totalAmount: number;
  requiredDepositAmount: number;
  depositPaid: boolean;
  paymentMethod: string;
  paymentInstructions: {
    method: string;
    qrCodeString?: string;
    vaNumber?: string;
    bankName?: string;
    amountDue: number;
    expiryTime: string;
    instructions: string;
  };
  fulfillmentPreference: "COMPLETE" | "PARTIAL";
  fulfillmentGroups: FulfillmentGroupSummary[];
}

export interface OrderTimelineEvent {
  milestone: string;
  description: string;
  timestamp: string;
  completed: boolean;
}

export interface OrderDetail {
  orderId: string;
  orderNumber: string;
  createdAt: string;
  status: string;
  totalAmount: number;
  requiredDepositAmount: number;
  depositPaid: boolean;
  paymentMethod: string;
  fulfillmentPreference: string;
  customerName: string;
  customerPhone: string;
  deliveryAddressSnapshot: string;
  customerNotes?: string;
  fulfillmentGroups: FulfillmentGroupSummary[];
  timeline: OrderTimelineEvent[];
}

export interface CustomerProfile {
  customerId: string;
  email: string;
  fullName: string;
  phone: string | null;
}

export interface PickupPass {
  orderNumber: string;
  fulfillmentGroupId: string;
  groupNumber: number;
  pickupStoreId: string;
  pickupStoreCode: string;
  pickupStoreName: string;
  pickupStoreAddress: string;
  operatingHours: string;
  contactPhone: string;
  pickupPassCode: string;
  qrPayload: string;
  stagingStatus: string;
  stagingRackLocation: string;
  stagedAt?: string;
  handedOverAt?: string;
  handedOverByStaffName?: string;
  recipientName: string;
  recipientPhone: string;
  totalAmount: number;
  requiredDepositAmount: number;
  depositPaid: boolean;
  remainingBalance: number;
  fullyPaid: boolean;
  readyForCollection: boolean;
  items: {
    productName: string;
    variantName: string;
    sku: string;
    quantity: number;
    procurementRequired: boolean;
  }[];
}

export interface StagePickupData {
  orderNumber: string;
  groupNumber?: number;
  stagingRackLocation: string;
  stagedByStaffName?: string;
  notes?: string;
}

export interface VerifyHandoverData {
  pickupPassCode: string;
  staffEmployeeName: string;
  recipientIdentityName?: string;
  recipientPhone?: string;
  handoverNotes?: string;
  settleRemainingBalance?: boolean;
}

export interface HandoverResult {
  success: boolean;
  orderNumber: string;
  groupNumber: number;
  fulfillmentGroupId: string;
  pickupPassCode: string;
  handedOverAt: string;
  staffEmployeeName: string;
  customerName: string;
  recipientIdentityName: string;
  settledAmount: number;
  message: string;
}

export interface WishlistItem {
  id: string;
  productId: string;
  variantId?: string;
  productName: string;
  variantName?: string;
  sku: string;
  categoryName: string;
  brandName: string;
  primaryImageUrl: string;
  commercialAvailability:
    | "IN_STOCK"
    | "AVAILABLE_PROCUREMENT_REQUIRED"
    | "PREORDER";
  leadTimeDays: number;
  inStockCount: number;
  originalAddedPrice: number;
  currentPrice: number;
  hasPriceDrop: boolean;
  priceDropAmount: number;
  priceDropPercentage: number;
  notes?: string;
  addedAt: string;
}

export interface WishlistSummary {
  items: WishlistItem[];
  totalItems: number;
  priceDropCount: number;
  totalPotentialSavings: number;
}
export interface DeliveryRescheduleRequest {
  id: string;
  requestedDate: string;
  requestedWindow: "MORNING" | "AFTERNOON";
  status: "PENDING" | "APPROVED" | "REJECTED";
  decisionNotes: string | null;
}

export interface DeliverySchedule {
  deliveryOrderId: string;
  deliveryOrderNumber: string;
  plannedDispatchAt: string | null;
  deliveryDate: string | null;
  deliveryWindow: "MORNING" | "AFTERNOON" | null;
  eligible: boolean;
  unavailableReason: string | null;
  requests: DeliveryRescheduleRequest[];
}

export interface ProductReviewItem {
  id: string;
  customerId: string;
  customerName: string;
  rating: number;
  title?: string;
  content: string;
  verifiedPurchase: boolean;
  createdAt: string;
}

export interface RatingDistribution {
  stars5: number;
  stars4: number;
  stars3: number;
  stars2: number;
  stars1: number;
}

export interface ProductReviewSummary {
  averageRating: number;
  totalReviews: number;
  distribution: RatingDistribution;
  reviews: ProductReviewItem[];
}

export interface ReviewEligibility {
  eligible: boolean;
  alreadyReviewed: boolean;
  existingReviewId?: string;
  orderNumber?: string;
  reason?: "AUTH_REQUIRED" | "NO_PURCHASE_FOUND" | "DELIVERY_PENDING" | string;
}

export interface SubmitReviewPayload {
  productId: string;
  productVariantId?: string;
  rating: number;
  title?: string;
  content: string;
}

export type StagedFurnitureType =
  | "SOFA"
  | "COFFEE_TABLE"
  | "CREDENZA"
  | "ARMCHAIR"
  | "DINING_SET"
  | "WARDROBE"
  | "FURNITURE_GENERAL";

export interface StagedFurnitureItem {
  instanceId: string;
  productId: string;
  variantId: string;
  name: string;
  furnitureType: StagedFurnitureType | string;
  widthCm: number;
  depthCm: number;
  heightCm: number;
  xCm: number;
  zCm: number;
  rotationDeg: number;
  colorHex: string;
  colorName: string;
  unitPrice: number;
}

export interface RoomSetPreset {
  presetCode: string;
  name: string;
  description: string;
  roomType: string;
  recommendedRoomWidthCm: number;
  recommendedRoomDepthCm: number;
  bundleDiscountPercent: number;
  totalNormalPrice: number;
  bundlePrice: number;
  items: StagedFurnitureItem[];
}

export interface CollisionPair {
  itemAInstanceId: string;
  itemAName: string;
  itemBInstanceId: string;
  itemBName: string;
  overlapWidthCm: number;
  overlapDepthCm: number;
  overlapAreaCm2: number;
  severity: "COLLISION" | "TIGHT_CLEARANCE" | string;
}

export interface BoundaryViolation {
  instanceId: string;
  itemName: string;
  overflowLeftCm: number;
  overflowRightCm: number;
  overflowTopCm: number;
  overflowBottomCm: number;
}

export interface BundlePricingSummary {
  itemCount: number;
  subtotal: number;
  bundleDiscountPercent: number;
  discountAmount: number;
  bundleTotal: number;
}

export interface RoomStagingValidationResponse {
  valid: boolean;
  status: "OPTIMAL" | "TIGHT" | "COLLISION" | "OUT_OF_BOUNDS" | string;
  roomAreaM2: number;
  occupiedAreaM2: number;
  floorCoveragePercent: number;
  collisions: CollisionPair[];
  boundaryViolations: BoundaryViolation[];
  bundlePricing: BundlePricingSummary;
}


