package com.pms.item;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/item-categories")
class CategoryController {

    private final CategoryService service;

    CategoryController(CategoryService service) {
        this.service = service;
    }

    @GetMapping @PreAuthorize("hasAuthority('ITEM_VIEW')")
    List<CategoryResponse> list() { return service.list(); }

    @PostMapping @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAuthority('ITEM_MANAGE')")
    CategoryResponse create(@Valid @RequestBody CategoryRequest req) { return service.create(req); }

    @PutMapping("/{id}") @PreAuthorize("hasAuthority('ITEM_MANAGE')")
    CategoryResponse update(@PathVariable UUID id, @Valid @RequestBody CategoryUpdateRequest req) { return service.update(id, req); }
}
