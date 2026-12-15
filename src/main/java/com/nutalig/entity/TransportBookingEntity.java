package com.nutalig.entity;

import com.nutalig.constant.TransportDeliveryStatus;
import com.nutalig.constant.TransportProvider;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.ZonedDateTime;

@Getter
@Setter
@Entity
@Table(name = "transport_booking", uniqueConstraints = {
        @UniqueConstraint(name = "uk_transport_booking_idempotency_key", columnNames = "idempotency_key")
})
public class TransportBookingEntity extends AuditDateEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "quote_request_id")
    private TransportQuoteRequestEntity quoteRequest;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "delivery_id")
    private PurchaseOrderDeliveryEntity delivery;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "transport_configuration_id")
    private TransportConfigurationEntity transportConfiguration;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "quote_id")
    private TransportQuoteEntity quote;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false, length = 30)
    private TransportProvider provider;

    @Column(name = "provider_order_id", length = 150)
    private String providerOrderId;

    @Column(name = "provider_quote_id", length = 100)
    private String providerQuoteId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private TransportDeliveryStatus status = TransportDeliveryStatus.BOOKING_PENDING;

    @Column(name = "vehicle_type", length = 100)
    private String vehicleType;

    @Column(name = "pickup_address", length = 2000)
    private String pickupAddress;

    @Column(name = "dropoff_address", length = 2000)
    private String dropoffAddress;

    @Column(name = "pickup_contact_name", length = 255)
    private String pickupContactName;

    @Column(name = "pickup_contact_phone", length = 100)
    private String pickupContactPhone;

    @Column(name = "dropoff_contact_name", length = 255)
    private String dropoffContactName;

    @Column(name = "dropoff_contact_phone", length = 100)
    private String dropoffContactPhone;

    @Column(name = "quoted_amount", precision = 18, scale = 2)
    private BigDecimal quotedAmount;

    @Column(name = "final_amount", precision = 18, scale = 2)
    private BigDecimal finalAmount;

    @Column(name = "currency", length = 10)
    private String currency = "THB";

    @Column(name = "estimated_pickup_at")
    private ZonedDateTime estimatedPickupAt;

    @Column(name = "estimated_delivery_at")
    private ZonedDateTime estimatedDeliveryAt;

    @Column(name = "driver_name", length = 255)
    private String driverName;

    @Column(name = "driver_phone", length = 100)
    private String driverPhone;

    @Column(name = "vehicle_plate", length = 100)
    private String vehiclePlate;

    @Column(name = "tracking_url", length = 1000)
    private String trackingUrl;

    @Column(name = "idempotency_key", nullable = false, length = 100)
    private String idempotencyKey;

    @Column(name = "request_payload", columnDefinition = "LONGTEXT")
    private String requestPayload;

    @Column(name = "response_payload", columnDefinition = "LONGTEXT")
    private String responsePayload;

    @Column(name = "last_error_code", length = 100)
    private String lastErrorCode;

    @Column(name = "last_error_message", length = 1000)
    private String lastErrorMessage;

    @Column(name = "created_by", length = 100)
    private String createdBy;

    @Column(name = "updated_by", length = 100)
    private String updatedBy;
}
