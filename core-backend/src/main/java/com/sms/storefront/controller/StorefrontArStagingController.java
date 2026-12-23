package com.sms.storefront.controller;

import com.sms.storefront.dto.ArRoomStagingDto.RoomSetPresetDto;
import com.sms.storefront.dto.ArRoomStagingDto.RoomStagingValidationRequest;
import com.sms.storefront.dto.ArRoomStagingDto.RoomStagingValidationResponse;
import com.sms.storefront.service.ArRoomStagingService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/storefront/ar-staging")
@RequiredArgsConstructor
public class StorefrontArStagingController {

    private final ArRoomStagingService arRoomStagingService;

    @GetMapping("/presets")
    public List<RoomSetPresetDto> getRoomSetPresets() {
        return arRoomStagingService.getRoomSetPresets();
    }

    @PostMapping("/validate")
    public RoomStagingValidationResponse validateRoomLayout(@RequestBody RoomStagingValidationRequest request) {
        return arRoomStagingService.validateRoomLayout(request);
    }
}
