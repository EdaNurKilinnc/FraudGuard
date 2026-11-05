package com.fraudguard.core.dto;

import com.fraudguard.core.entity.FraudTransaction;
import com.fraudguard.core.entity.TransactionStatus;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public record FraudTransactionResponse(
        Long id,
        String merchantId,
        String customerId,
        BigDecimal amount,
        LocalDateTime transactionDate,
        String status
) {

    public static FraudTransactionResponse fromEntity(
            FraudTransaction transaction) {

        TransactionStatus status = transaction.getStatus();
        return new FraudTransactionResponse(
                transaction.getId(),
                transaction.getMerchantId(),
                transaction.getCustomerId(),
                transaction.getAmount(),
                transaction.getTransactionDate(),
                status == null ? null : status.name()
        );
    }
}