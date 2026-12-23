package com.sms.fleet;

import com.sms.common.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "customer_eta_notification")
@Getter
@Setter
@NoArgsConstructor
public class CustomerEtaNotification extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vehicle_id", nullable = false)
    private Vehicle vehicle;

    @Column(name = "delivery_order_number", nullable = false, length = 60)
    private String deliveryOrderNumber;

    @Column(name = "customer_name", nullable = false, length = 120)
    private String customerName;

    @Column(name = "customer_phone", nullable = false, length = 40)
    private String customerPhone;

    @Column(name = "destination_lat", nullable = false)
    private double destinationLat;

    @Column(name = "destination_lng", nullable = false)
    private double destinationLng;

    @Column(name = "distance_remaining_km")
    private double distanceRemainingKm;

    @Column(name = "estimated_minutes")
    private int estimatedMinutes;

    @Column(name = "eta_timestamp")
    private Instant etaTimestamp;

    @Column(name = "trigger_threshold_min", nullable = false)
    private int triggerThresholdMin = 15;

    @Column(name = "status", nullable = false, length = 30)
    private String status = "SCHEDULED";

    @Column(name = "channel", nullable = false, length = 30)
    private String channel = "WHATSAPP";

    @Column(name = "message_preview", columnDefinition = "TEXT")
    private String messagePreview;

    @Column(name = "sent_at")
    private Instant sentAt;
}
