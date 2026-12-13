package com.pms.cost;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(schema = "cost", name = "lifecycle_history")
@Getter
@Setter
class CostLifecycleHistory {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private CostLifecycleEntityType entityType;

    @Column(nullable = false)
    private UUID entityId;

    @Enumerated(EnumType.STRING)
    @Column(length = 15)
    private CostLifecycleStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private CostLifecycleStatus toStatus;

    private UUID actor;

    @Column(nullable = false)
    private Instant at = Instant.now();

    @Column(length = 500)
    private String reason;
}
