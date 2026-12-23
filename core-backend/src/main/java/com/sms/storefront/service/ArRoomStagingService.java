package com.sms.storefront.service;

import com.sms.storefront.dto.ArRoomStagingDto.BoundaryViolationDto;
import com.sms.storefront.dto.ArRoomStagingDto.BundlePricingSummaryDto;
import com.sms.storefront.dto.ArRoomStagingDto.CollisionPairDto;
import com.sms.storefront.dto.ArRoomStagingDto.RoomSetPresetDto;
import com.sms.storefront.dto.ArRoomStagingDto.RoomStagingValidationRequest;
import com.sms.storefront.dto.ArRoomStagingDto.RoomStagingValidationResponse;
import com.sms.storefront.dto.ArRoomStagingDto.StagedFurnitureItemDto;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Multi-Item AR Room Staging & Living Room Set Bundling Service (P.40).
 *
 * Pure visual merchandising, spatial collision overlap detection, room boundary validation,
 * and retail furniture set bundle calculation. Strictly non-banking (zero payment/credit processing).
 */
@Service
public class ArRoomStagingService {

    private static final int DEFAULT_MIN_WALKWAY_CM = 30;
    private static final double EPSILON_CM = 0.01;

    public List<RoomSetPresetDto> getRoomSetPresets() {
        List<StagedFurnitureItemDto> scandiLivingItems = List.of(
                new StagedFurnitureItemDto(
                        "scandi-sofa-1",
                        "prod-sofa-3s",
                        "var-sofa-3s-charcoal",
                        "Sofa 3-Seater Skandinavia",
                        "SOFA",
                        210, 90, 85,
                        200.0, 75.0, 0,
                        "#374151", "Charcoal Grey",
                        BigDecimal.valueOf(4850000)
                ),
                new StagedFurnitureItemDto(
                        "scandi-table-1",
                        "prod-coffee-table",
                        "var-coffee-oak",
                        "Meja Tamu Coffee Table Oak",
                        "COFFEE_TABLE",
                        120, 60, 42,
                        200.0, 195.0, 0,
                        "#B45309", "Warm Oak",
                        BigDecimal.valueOf(1450000)
                ),
                new StagedFurnitureItemDto(
                        "scandi-credenza-1",
                        "prod-credenza-tv",
                        "var-credenza-walnut",
                        "Credenza Rak TV Minimalis 180cm",
                        "CREDENZA",
                        180, 45, 65,
                        200.0, 310.0, 0,
                        "#78350F", "Walnut Solid",
                        BigDecimal.valueOf(2650000)
                )
        );

        List<StagedFurnitureItemDto> compactLivingItems = List.of(
                new StagedFurnitureItemDto(
                        "compact-sofa-1",
                        "prod-sofa-3s",
                        "var-sofa-3s-cream",
                        "Sofa 3-Seater Skandinavia",
                        "SOFA",
                        210, 90, 85,
                        160.0, 75.0, 0,
                        "#D6D3D1", "Cream Boucle",
                        BigDecimal.valueOf(4850000)
                ),
                new StagedFurnitureItemDto(
                        "compact-table-1",
                        "prod-coffee-table",
                        "var-coffee-oak",
                        "Meja Tamu Coffee Table Oak",
                        "COFFEE_TABLE",
                        120, 60, 42,
                        160.0, 195.0, 0,
                        "#B45309", "Warm Oak",
                        BigDecimal.valueOf(1450000)
                )
        );

        List<StagedFurnitureItemDto> diningFamilyItems = List.of(
                new StagedFurnitureItemDto(
                        "dining-table-1",
                        "prod-dining-6s",
                        "var-dining-walnut",
                        "Set Meja Makan 6 Kursi Marmer",
                        "DINING_SET",
                        160, 90, 75,
                        170.0, 145.0, 0,
                        "#78350F", "Walnut Solid",
                        BigDecimal.valueOf(5900000)
                ),
                new StagedFurnitureItemDto(
                        "dining-credenza-1",
                        "prod-credenza-tv",
                        "var-credenza-walnut",
                        "Credenza Bufet Ruang Makan 180cm",
                        "CREDENZA",
                        180, 45, 65,
                        170.0, 295.0, 0,
                        "#78350F", "Walnut Solid",
                        BigDecimal.valueOf(2650000)
                )
        );

        return List.of(
                buildPreset(
                        "LIVING_SCANDI_SET",
                        "Paket Ruang Tamu Skandinavia (3 Item)",
                        "Set lengkap Sofa 3-Seater + Coffee Table Oak + Credenza TV 180cm dengan tata letak ergonomis.",
                        "LIVING_ROOM",
                        400, 360,
                        scandiLivingItems
                ),
                buildPreset(
                        "LIVING_COMPACT_SET",
                        "Paket Ruang Tamu Kompak (2 Item)",
                        "Ideal untuk apartemen atau ruang keluarga 3.2m × 2.8m dengan jarak sirkulasi lega.",
                        "LIVING_ROOM",
                        320, 280,
                        compactLivingItems
                ),
                buildPreset(
                        "DINING_FAMILY_SET",
                        "Paket Ruang Makan Keluarga (2 Item)",
                        "Meja makan 6 kursi dipadukan bufet credenza penyimpanan peralatan makan.",
                        "DINING_ROOM",
                        360, 350,
                        diningFamilyItems
                )
        );
    }

    public RoomStagingValidationResponse validateRoomLayout(RoomStagingValidationRequest request) {
        int roomWidthCm = Math.max(100, request.roomWidthCm());
        int roomDepthCm = Math.max(100, request.roomDepthCm());
        int minWalkwayCm = request.minWalkwayCm() != null && request.minWalkwayCm() >= 0
                ? request.minWalkwayCm()
                : DEFAULT_MIN_WALKWAY_CM;
        List<StagedFurnitureItemDto> items = request.items() != null ? request.items() : List.of();

        List<BoundingBox> boxes = new ArrayList<>(items.size());
        List<BoundaryViolationDto> boundaryViolations = new ArrayList<>();
        double occupiedAreaCm2 = 0.0;

        for (StagedFurnitureItemDto item : items) {
            BoundingBox box = toBoundingBox(item);
            boxes.add(box);
            occupiedAreaCm2 += (double) Math.max(0, item.widthCm()) * Math.max(0, item.depthCm());

            double overflowLeft = Math.max(0.0, -box.minX);
            double overflowRight = Math.max(0.0, box.maxX - roomWidthCm);
            double overflowTop = Math.max(0.0, -box.minZ);
            double overflowBottom = Math.max(0.0, box.maxZ - roomDepthCm);

            if (overflowLeft > EPSILON_CM || overflowRight > EPSILON_CM
                    || overflowTop > EPSILON_CM || overflowBottom > EPSILON_CM) {
                boundaryViolations.add(new BoundaryViolationDto(
                        item.instanceId(),
                        item.name(),
                        round1(overflowLeft),
                        round1(overflowRight),
                        round1(overflowTop),
                        round1(overflowBottom)
                ));
            }
        }

        List<CollisionPairDto> collisions = new ArrayList<>();
        boolean hasTightClearance = false;

        for (int i = 0; i < items.size(); i++) {
            for (int j = i + 1; j < items.size(); j++) {
                StagedFurnitureItemDto a = items.get(i);
                StagedFurnitureItemDto b = items.get(j);
                BoundingBox boxA = boxes.get(i);
                BoundingBox boxB = boxes.get(j);

                double overlapW = Math.min(boxA.maxX, boxB.maxX) - Math.max(boxA.minX, boxB.minX);
                double overlapD = Math.min(boxA.maxZ, boxB.maxZ) - Math.max(boxA.minZ, boxB.minZ);

                if (overlapW > EPSILON_CM && overlapD > EPSILON_CM) {
                    collisions.add(new CollisionPairDto(
                            a.instanceId(),
                            a.name(),
                            b.instanceId(),
                            b.name(),
                            round1(overlapW),
                            round1(overlapD),
                            round1(overlapW * overlapD),
                            "COLLISION"
                    ));
                } else if (minWalkwayCm > 0) {
                    double gapX = Math.max(0.0, Math.max(boxA.minX - boxB.maxX, boxB.minX - boxA.maxX));
                    double gapZ = Math.max(0.0, Math.max(boxA.minZ - boxB.maxZ, boxB.minZ - boxA.maxZ));
                    double edgeDistance = Math.hypot(gapX, gapZ);
                    if (edgeDistance < minWalkwayCm - EPSILON_CM) {
                        hasTightClearance = true;
                    }
                }
            }
        }

        double roomAreaCm2 = (double) roomWidthCm * roomDepthCm;
        double roomAreaM2 = round2(roomAreaCm2 / 10000.0);
        double occupiedAreaM2 = round2(occupiedAreaCm2 / 10000.0);
        double floorCoveragePercent = roomAreaCm2 > 0 ? round1((occupiedAreaCm2 / roomAreaCm2) * 100.0) : 0.0;

        boolean hasCollisions = !collisions.isEmpty();
        boolean hasBoundaryViolations = !boundaryViolations.isEmpty();
        boolean valid = !hasCollisions && !hasBoundaryViolations;

        String status;
        if (hasCollisions) {
            status = "COLLISION";
        } else if (hasBoundaryViolations) {
            status = "OUT_OF_BOUNDS";
        } else if (hasTightClearance || floorCoveragePercent > 65.0) {
            status = "TIGHT";
        } else {
            status = "OPTIMAL";
        }

        BundlePricingSummaryDto bundlePricing = calculateBundlePricing(items);

        return new RoomStagingValidationResponse(
                valid,
                status,
                roomAreaM2,
                occupiedAreaM2,
                floorCoveragePercent,
                collisions,
                boundaryViolations,
                bundlePricing
        );
    }

    public BundlePricingSummaryDto calculateBundlePricing(List<StagedFurnitureItemDto> items) {
        int count = items != null ? items.size() : 0;
        BigDecimal subtotal = BigDecimal.ZERO;
        if (items != null) {
            for (StagedFurnitureItemDto item : items) {
                if (item.unitPrice() != null) {
                    subtotal = subtotal.add(item.unitPrice());
                }
            }
        }

        int discountPercent = resolveBundleDiscountPercent(count);
        BigDecimal discountAmount = subtotal
                .multiply(BigDecimal.valueOf(discountPercent))
                .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
        BigDecimal bundleTotal = subtotal.subtract(discountAmount);

        return new BundlePricingSummaryDto(count, subtotal, discountPercent, discountAmount, bundleTotal);
    }

    public int resolveBundleDiscountPercent(int itemCount) {
        if (itemCount >= 4) {
            return 12;
        }
        if (itemCount == 3) {
            return 8;
        }
        if (itemCount == 2) {
            return 5;
        }
        return 0;
    }

    private RoomSetPresetDto buildPreset(
            String presetCode,
            String name,
            String description,
            String roomType,
            int recommendedRoomWidthCm,
            int recommendedRoomDepthCm,
            List<StagedFurnitureItemDto> items
    ) {
        BundlePricingSummaryDto pricing = calculateBundlePricing(items);
        return new RoomSetPresetDto(
                presetCode,
                name,
                description,
                roomType,
                recommendedRoomWidthCm,
                recommendedRoomDepthCm,
                pricing.bundleDiscountPercent(),
                pricing.subtotal(),
                pricing.bundleTotal(),
                items
        );
    }

    private BoundingBox toBoundingBox(StagedFurnitureItemDto item) {
        double radians = Math.toRadians(item.rotationDeg());
        double absCos = Math.abs(Math.cos(radians));
        double absSin = Math.abs(Math.sin(radians));

        double effectiveW = item.widthCm() * absCos + item.depthCm() * absSin;
        double effectiveD = item.widthCm() * absSin + item.depthCm() * absCos;

        return new BoundingBox(
                item.xCm() - effectiveW / 2.0,
                item.xCm() + effectiveW / 2.0,
                item.zCm() - effectiveD / 2.0,
                item.zCm() + effectiveD / 2.0
        );
    }

    private double round1(double val) {
        return Math.round(val * 10.0) / 10.0;
    }

    private double round2(double val) {
        return Math.round(val * 100.0) / 100.0;
    }

    private record BoundingBox(double minX, double maxX, double minZ, double maxZ) {
    }
}
