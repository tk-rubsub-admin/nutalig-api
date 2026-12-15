package com.nutalig.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

@Getter
@Setter
@Entity
@Table(name = "sales_order_payment_schedule_detail",
        uniqueConstraints = @UniqueConstraint(name = "uk_payment_schedule_detail", columnNames = {"payment_schedule_id", "sales_order_detail_id"}))
public class SalesOrderPaymentScheduleDetailEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payment_schedule_id", nullable = false)
    private SalesOrderPaymentScheduleEntity paymentSchedule;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sales_order_detail_id", nullable = false)
    private SalesOrderDetailEntity salesOrderDetail;

    @Column(name = "quantity", precision = 18, scale = 5, nullable = false)
    private BigDecimal quantity = BigDecimal.ZERO;
}
