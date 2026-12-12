package com.pms.notification;

import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** In-app notification inbox endpoints (paginated per doc 08 §2). */
@RestController
@RequestMapping("/api/v1/notifications")
class NotificationController {

    private final NotificationService service;

    NotificationController(NotificationService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('NOTIF_VIEW')")
    ResponseEntity<List<NotificationResponse>> list(@RequestParam(required = false) Boolean unreadOnly,
                                                    @RequestParam(defaultValue = "0") int page,
                                                    @RequestParam(defaultValue = "50") int size) {
        NotificationPage res = service.list(unreadOnly, page, size);
        return ResponseEntity.ok().header("X-Total-Count", String.valueOf(res.totalCount())).body(res.items());
    }

    @GetMapping("/unread-count")
    @PreAuthorize("hasAuthority('NOTIF_VIEW')")
    UnreadCountResponse unreadCount() {
        return service.unreadCount();
    }

    @PostMapping("/{id}/read")
    @PreAuthorize("hasAuthority('NOTIF_VIEW')")
    NotificationResponse markRead(@PathVariable UUID id) {
        return service.markRead(id);
    }

    @PostMapping("/read-all")
    @PreAuthorize("hasAuthority('NOTIF_VIEW')")
    ReadAllResponse markAllRead() {
        return service.markAllRead();
    }
}
