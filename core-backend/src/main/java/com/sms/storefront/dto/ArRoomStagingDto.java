package com.sms.storefront.dto;

import java.math.BigDecimal;
import java.util.List;

public final class ArRoomStagingDto {

    private ArRoomStagingDto() {
    }

    public record StagedFurnitureItemDto(
            String instanceId,
            String productId,
            String variantId,
            String name,
            String furnitureType,
            int widthCm,
            int depthCm,
            int heightCm,
            double xCm,
            double zCm,
            int rotationDeg,
            String colorHex,
            String colorName,
            BigDecimal unitPrice
    ) {
    }

    public record RoomSetPresetDto(
            String presetCode,
            String name,
            String description,
            String roomType,
            int recommendedRoomWidthCm,
            int recommendedRoomDepthCm,
            int bundleDiscountPercent,
            BigDecimal totalNormalPrice,
            BigDecimal bundlePrice,
            List<StagedFurnitureItemDto> items
    ) {
    }

    public record RoomStagingValidationRequest(
            int roomWidthCm,
            int roomDepthCm,
            Integer minWalkwayCm,
            List<StagedFurnitureItemDto> items
    ) {
    }

    public record CollisionPairDto(
            String itemAInstanceId,
            String itemAName,
            String itemBInstanceId,
            String itemBName,
            double overlapWidthCm,
            double overlapDepthCm,
            double overlapAreaCm2,
            String severity
    ) {
    }

    public record BoundaryViolationDto(
            String instanceId,
            String itemName,
            double overflowLeftCm,
            double overflowRightCm,
            double overflowTopCm,
            double overflowBottomCm
    ) {
    }

    public record BundlePricingSummaryDto(
            int itemCount,
            BigDecimal subtotal,
            int bundleDiscountPercent,
            BigDecimal discountAmount,
            BigDecimal bundleTotal
    ) {
    }

    public record RoomStagingValidationResponse(
            boolean valid,
            String status,
            double roomAreaM2,
            double occupiedAreaM2,
            double floorCoveragePercent,
            List<CollisionPairDto> collisions,
            List<BoundaryViolationDto> boundaryViolations,
            BundlePricingSummaryDto bundlePricing
    ) {
    }
}
