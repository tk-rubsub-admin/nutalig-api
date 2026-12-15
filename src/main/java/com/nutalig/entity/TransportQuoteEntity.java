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
@Table(name = "transport_quote")
public class TransportQuoteEntity extends AuditDateEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "quote_request_id")
    private TransportQuoteRequestEntity quoteRequest;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "delivery_id")
    private PurchaseOrderDeliveryEntity delivery;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false, length = 30)
    private TransportProvider provider;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "transport_configuration_id")
    private TransportConfigurationEntity transportConfiguration;

    @Column(name = "provider_quote_id", length = 100)
    private String providerQuoteId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private TransportDeliveryStatus status = TransportDeliveryStatus.QUOTE_REQUESTED;

    @Column(name = "vehicle_type", length = 100)
    private String vehicleType;

    @Column(name = "pickup_address", length = 2000)
    private String pickupAddress;

    @Column(name = "dropoff_address", length = 2000)
    private String dropoffAddress;

    @Column(name = "quoted_amount", precision = 18, scale = 2)
    private BigDecimal quotedAmount;

    @Column(name = "currency", length = 10)
    private String currency = "THB";

    @Column(name = "estimated_pickup_at")
    private ZonedDateTime estimatedPickupAt;

    @Column(name = "estimated_delivery_at")
    private ZonedDateTime estimatedDeliveryAt;

    @Column(name = "expires_at")
    private ZonedDateTime expiresAt;

    @Column(name = "request_payload", columnDefinition = "LONGTEXT")
    private String requestPayload;

    @Column(name = "response_payload", columnDefinition = "LONGTEXT")
    private String responsePayload;

    @Column(name = "error_code", length = 100)
    private String lastErrorCode;

    @Column(name = "error_message", length = 1000)
    private String lastErrorMessage;

    @Column(name = "requested_at")
    private ZonedDateTime requestedAt;

    @Column(name = "responded_at")
    private ZonedDateTime respondedAt;

    @Column(name = "created_by", length = 100)
    private String createdBy;
}
