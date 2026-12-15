package com.nutalig.entity;

import com.nutalig.constant.TransportQuoteRequestStatus;
import com.nutalig.constant.TransportQuoteSourceType;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.ZonedDateTime;

@Getter
@Setter
@Entity
@Table(name = "transport_quote_request", uniqueConstraints = {
        @UniqueConstraint(name = "uk_transport_quote_request_no", columnNames = "request_no")
})
public class TransportQuoteRequestEntity extends AuditDateEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_no", nullable = false, length = 100)
    private String requestNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, length = 30)
    private TransportQuoteSourceType sourceType;

    @Column(name = "purchase_order_no", length = 50)
    private String purchaseOrderNo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "delivery_id")
    private PurchaseOrderDeliveryEntity delivery;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private TransportQuoteRequestStatus status = TransportQuoteRequestStatus.QUOTING;

    @Column(name = "pickup_address_json", columnDefinition = "LONGTEXT")
    private String pickupAddressJson;

    @Column(name = "dropoff_address_json", columnDefinition = "LONGTEXT")
    private String dropoffAddressJson;

    @Column(name = "package_json", columnDefinition = "LONGTEXT")
    private String packageJson;

    @Column(name = "requested_pickup_at")
    private ZonedDateTime requestedPickupAt;

    @Column(name = "selected_quote_id")
    private Long selectedQuoteId;

    @Column(name = "expires_at")
    private ZonedDateTime expiresAt;

    @Column(name = "created_by", length = 100)
    private String createdBy;

    @Column(name = "updated_by", length = 100)
    private String updatedBy;
}
