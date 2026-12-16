package com.pms.item;

import com.pms.platform.web.Pagination;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/items")
class ItemController {

    private final ItemService service;

    ItemController(ItemService service) {
        this.service = service;
    }

    @GetMapping @PreAuthorize("hasAuthority('ITEM_VIEW')")
    ResponseEntity<List<ItemResponse>> list(@RequestParam(required = false) String kind, @RequestParam(required = false) String q,
                                            @RequestParam(required = false) String status,
                                            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return Pagination.paged(service.list(kind, q, status), page, size);
    }

    @GetMapping("/{id}") @PreAuthorize("hasAuthority('ITEM_VIEW')")
    ItemResponse get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAuthority('ITEM_MANAGE')")
    ItemResponse create(@Valid @RequestBody ItemRequest req) { return service.create(req); }

    @PutMapping("/{id}") @PreAuthorize("hasAuthority('ITEM_MANAGE')")
    ItemResponse update(@PathVariable UUID id, @Valid @RequestBody ItemUpdateRequest req) { return service.update(id, req); }

    @PostMapping("/{id}/deactivate") @PreAuthorize("hasAuthority('ITEM_MANAGE')")
    ItemResponse deactivate(@PathVariable UUID id) { return service.setActive(id, false); }

    @PostMapping("/{id}/activate") @PreAuthorize("hasAuthority('ITEM_MANAGE')")
    ItemResponse activate(@PathVariable UUID id) { return service.setActive(id, true); }
}
