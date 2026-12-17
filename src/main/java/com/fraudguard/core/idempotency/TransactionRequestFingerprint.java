package com.fraudguard.core.idempotency;

import com.fraudguard.core.entity.FraudTransaction;
import org.springframework.stereotype.Component;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

@Component
public class TransactionRequestFingerprint {
    public String calculate(Long companyId, FraudTransaction transaction) {
        try {
            var bytes = new ByteArrayOutputStream();
            try (var output = new DataOutputStream(bytes)) {
                // Length prefixes prevent ambiguous concatenation of identifiers.
                for (String value : new String[]{"POST:/api/v1/transactions/process:v1", companyId.toString(),
                        transaction.getMerchantId(), transaction.getCustomerId(),
                        transaction.getAmount().stripTrailingZeros().toPlainString()}) {
                    byte[] field = value.getBytes(StandardCharsets.UTF_8);
                    output.writeInt(field.length);
                    output.write(field);
                }
            }
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
        } catch (java.io.IOException | java.security.NoSuchAlgorithmException failure) {
            throw new IllegalStateException("İstek özeti üretilemedi.", failure);
        }
    }
}
