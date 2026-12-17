package com.fraudguard.core.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;
import com.fraudguard.core.fraud.FraudRuleResult;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.util.List;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "transactions")
public class FraudTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "company_id", nullable = false)
    private Company company;

    @Column(nullable = false)
    private String merchantId; // İşlemi gönderen firma

    @Column(nullable = false)
    private String customerId; // İşlemi yapan müşteri

    @NotNull(message = "İşlem tutarı boş bırakılamaz.")
    @Positive(message = "İşlem tutarı sıfırdan büyük olmalıdır.")
    @Column(nullable = false)
    private BigDecimal amount; // İşlem tutarı

    private LocalDateTime transactionDate; // İşlemin değerlendirilme zamanı

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    private TransactionStatus status;

    private Integer riskScore;

    @Column(length = 64)
    private String assessmentVersion;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private List<FraudRuleResult> matchedRules;
}