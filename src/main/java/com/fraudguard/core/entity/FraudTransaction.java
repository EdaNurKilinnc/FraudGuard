package com.fraudguard.core.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "transactions")
public class FraudTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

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
    private TransactionStatus status;
}