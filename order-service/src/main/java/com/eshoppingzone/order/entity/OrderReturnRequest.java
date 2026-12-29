package com.eshoppingzone.order.entity;

import com.eshoppingzone.order.enums.RefundStatus;
import com.eshoppingzone.order.enums.ReturnStatus;
import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "order_returns", uniqueConstraints = @UniqueConstraint(name = "uk_return_order", columnNames = "order_id"))
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class OrderReturnRequest {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 30)
    private ReturnStatus status;
    @Column(nullable = false, length = 1000)
    private String reason;
    @Column(name = "customer_remarks", length = 1000)
    private String customerRemarks;
    @Column(length = 1000)
    private String remarks;
    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt;
    @Column(name = "reviewed_at")
    private Instant reviewedAt;
    @Column(name = "reviewed_by")
    private Long reviewedBy;
    @Column(name = "picked_up_at")
    private Instant pickedUpAt;
    @Column(name = "returned_at")
    private Instant returnedAt;
    @Column(name = "completed_at")
    private Instant completedAt;
    @Column(name = "refund_id")
    private Long refundId;
    @Column(name = "refund_amount", precision = 19, scale = 2)
    private BigDecimal refundAmount;
    @Enumerated(EnumType.STRING) @Column(name = "refund_status", length = 30)
    private RefundStatus refundStatus;
    @Column(name = "restocked_at")
    private Instant restockedAt;
    @Version @Column(nullable = false)
    private Long version;
}
