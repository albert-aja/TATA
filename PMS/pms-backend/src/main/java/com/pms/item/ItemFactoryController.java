package com.pms.item;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
class ItemFactoryController {

    private final ItemFactoryService service;

    ItemFactoryController(ItemFactoryService service) {
        this.service = service;
    }

    @PutMapping("/factories/{factoryId}/items/{itemId}") @PreAuthorize("hasAuthority('ITEM_VIEW')")
    ItemFactoryResponse set(@PathVariable UUID factoryId, @PathVariable UUID itemId, @Valid @RequestBody ItemFactoryRequest req) {
        return service.set(factoryId, itemId, req);
    }

    @GetMapping("/factories/{factoryId}/items") @PreAuthorize("hasAuthority('ITEM_VIEW')")
    List<ItemFactoryListItem> forFactory(@PathVariable UUID factoryId) { return service.listForFactory(factoryId); }

    @GetMapping("/items/{id}/factories") @PreAuthorize("hasAuthority('ITEM_VIEW')")
    List<ItemFactoryResponse> forItem(@PathVariable UUID id) { return service.listForItem(id); }
}
