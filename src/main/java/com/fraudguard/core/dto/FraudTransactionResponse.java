package com.fraudguard.core.dto;

import com.fraudguard.core.entity.FraudTransaction;
import com.fraudguard.core.entity.TransactionStatus;
import java.math.BigDecimal;
import java.util.List;
import com.fraudguard.core.fraud.FraudRuleResult;
import java.time.LocalDateTime;

public record FraudTransactionResponse(
        Long id,
        Long companyId,
        String merchantId,
        String customerId,
        BigDecimal amount,
        LocalDateTime transactionDate,
        String status,
        Integer riskScore,
        String assessmentVersion,
        List<FraudRuleResult> matchedRules
) {

    public static FraudTransactionResponse fromEntity(
            FraudTransaction transaction) {

        TransactionStatus status = transaction.getStatus();
        return new FraudTransactionResponse(
                transaction.getId(),
                transaction.getCompany().getId(),
                transaction.getMerchantId(),
                transaction.getCustomerId(),
                transaction.getAmount(),
                transaction.getTransactionDate(),
                status == null ? null : status.name(),
                transaction.getRiskScore(),
                transaction.getAssessmentVersion(),
                transaction.getMatchedRules() == null ? null : List.copyOf(transaction.getMatchedRules())
        );
    }
}