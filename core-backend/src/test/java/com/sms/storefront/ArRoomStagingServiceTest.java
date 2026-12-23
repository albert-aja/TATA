package com.sms.storefront;

import com.sms.storefront.dto.ArRoomStagingDto.RoomSetPresetDto;
import com.sms.storefront.dto.ArRoomStagingDto.RoomStagingValidationRequest;
import com.sms.storefront.dto.ArRoomStagingDto.RoomStagingValidationResponse;
import com.sms.storefront.dto.ArRoomStagingDto.StagedFurnitureItemDto;
import com.sms.storefront.service.ArRoomStagingService;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ArRoomStagingServiceTest {

    private ArRoomStagingService stagingService;

    @BeforeEach
    void setUp() {
        stagingService = new ArRoomStagingService();
    }

    @Test
    @DisplayName("Should return curated multi-item room presets that are collision-free")
    void testRoomSetPresetsAreValidAndCollisionFree() {
        List<RoomSetPresetDto> presets = stagingService.getRoomSetPresets();

        assertThat(presets).hasSizeGreaterThanOrEqualTo(3);
        RoomSetPresetDto livingScandi = presets.stream()
                .filter(p -> "LIVING_SCANDI_SET".equals(p.presetCode()))
                .findFirst()
                .orElseThrow();

        assertThat(livingScandi.items()).hasSize(3);
        assertThat(livingScandi.bundleDiscountPercent()).isEqualTo(8);
        assertThat(livingScandi.bundlePrice()).isLessThan(livingScandi.totalNormalPrice());

        for (RoomSetPresetDto preset : presets) {
            RoomStagingValidationResponse validation = stagingService.validateRoomLayout(
                    new RoomStagingValidationRequest(
                            preset.recommendedRoomWidthCm(),
                            preset.recommendedRoomDepthCm(),
                            30,
                            preset.items()
                    )
            );
            assertThat(validation.valid()).as("Preset %s should be valid", preset.presetCode()).isTrue();
            assertThat(validation.collisions()).isEmpty();
            assertThat(validation.boundaryViolations()).isEmpty();
            assertThat(validation.status()).isEqualTo("OPTIMAL");
        }
    }

    @Test
    @DisplayName("Should detect exact overlap collision between 3-seater sofa and coffee table")
    void testDetectsCollisionOverlap() {
        StagedFurnitureItemDto sofa = new StagedFurnitureItemDto(
                "sofa-1", "p-1", "v-1", "Sofa 3-Seater", "SOFA",
                210, 90, 85, 200.0, 100.0, 0, "#374151", "Charcoal", BigDecimal.valueOf(4850000)
        );
        StagedFurnitureItemDto coffeeTable = new StagedFurnitureItemDto(
                "table-1", "p-2", "v-2", "Coffee Table", "COFFEE_TABLE",
                120, 60, 42, 200.0, 145.0, 0, "#B45309", "Oak", BigDecimal.valueOf(1450000)
        );

        RoomStagingValidationResponse response = stagingService.validateRoomLayout(
                new RoomStagingValidationRequest(400, 360, 30, List.of(sofa, coffeeTable))
        );

        assertThat(response.valid()).isFalse();
        assertThat(response.status()).isEqualTo("COLLISION");
        assertThat(response.collisions()).hasSize(1);
        assertThat(response.collisions().get(0).itemAInstanceId()).isEqualTo("sofa-1");
        assertThat(response.collisions().get(0).itemBInstanceId()).isEqualTo("table-1");
        // Sofa Z: [55, 145], Table Z: [115, 175] -> overlapD = 30cm, overlapW = 120cm
        assertThat(response.collisions().get(0).overlapWidthCm()).isEqualTo(120.0);
        assertThat(response.collisions().get(0).overlapDepthCm()).isEqualTo(30.0);
        assertThat(response.collisions().get(0).overlapAreaCm2()).isEqualTo(3600.0);
    }

    @Test
    @DisplayName("Should account for 90-degree rotation when checking collision overlaps")
    void testDetectsCollisionAfterRotation() {
        // Unrotated credenza (180x45) at (180, 180) vs rotated coffee table (120x60 -> 60x120 at 90 deg) at (180, 250)
        // Credenza Z: [157.5, 202.5]. Rotated Table Z: [190, 310] -> overlapD = 12.5cm!
        StagedFurnitureItemDto credenza = new StagedFurnitureItemDto(
                "cred-1", "p-3", "v-3", "Credenza TV", "CREDENZA",
                180, 45, 65, 180.0, 180.0, 0, "#78350F", "Walnut", BigDecimal.valueOf(2650000)
        );
        StagedFurnitureItemDto rotatedTable = new StagedFurnitureItemDto(
                "table-rot", "p-2", "v-2", "Coffee Table", "COFFEE_TABLE",
                120, 60, 42, 180.0, 250.0, 90, "#B45309", "Oak", BigDecimal.valueOf(1450000)
        );

        RoomStagingValidationResponse response = stagingService.validateRoomLayout(
                new RoomStagingValidationRequest(400, 400, 30, List.of(credenza, rotatedTable))
        );

        assertThat(response.valid()).isFalse();
        assertThat(response.status()).isEqualTo("COLLISION");
        assertThat(response.collisions()).hasSize(1);
        assertThat(response.collisions().get(0).overlapWidthCm()).isEqualTo(60.0);
        assertThat(response.collisions().get(0).overlapDepthCm()).isEqualTo(12.5);
    }

    @Test
    @DisplayName("Should detect boundary violation when furniture overflows room walls")
    void testDetectsBoundaryViolation() {
        StagedFurnitureItemDto sofa = new StagedFurnitureItemDto(
                "sofa-oob", "p-1", "v-1", "Sofa 3-Seater", "SOFA",
                210, 90, 85, 50.0, 100.0, 0, "#374151", "Charcoal", BigDecimal.valueOf(4850000)
        );

        RoomStagingValidationResponse response = stagingService.validateRoomLayout(
                new RoomStagingValidationRequest(350, 300, 30, List.of(sofa))
        );

        assertThat(response.valid()).isFalse();
        assertThat(response.status()).isEqualTo("OUT_OF_BOUNDS");
        assertThat(response.boundaryViolations()).hasSize(1);
        // x=50, halfW=105 -> minX = -55 -> overflowLeft = 55cm
        assertThat(response.boundaryViolations().get(0).overflowLeftCm()).isEqualTo(55.0);
    }

    @Test
    @DisplayName("Should apply tiered living room set bundle discounts (2 items: 5%, 3 items: 8%, 4+ items: 12%)")
    void testBundleDiscountTiers() {
        assertThat(stagingService.resolveBundleDiscountPercent(1)).isEqualTo(0);
        assertThat(stagingService.resolveBundleDiscountPercent(2)).isEqualTo(5);
        assertThat(stagingService.resolveBundleDiscountPercent(3)).isEqualTo(8);
        assertThat(stagingService.resolveBundleDiscountPercent(4)).isEqualTo(12);
        assertThat(stagingService.resolveBundleDiscountPercent(6)).isEqualTo(12);
    }
}
