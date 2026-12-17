package com.fraudguard.core.dto;

import java.util.List;

public record FraudTransactionPageResponse(
        List<FraudTransactionResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
