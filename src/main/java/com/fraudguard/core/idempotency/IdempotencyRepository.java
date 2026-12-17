package com.fraudguard.core.idempotency;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.stereotype.Repository;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

@Repository
public class IdempotencyRepository {
    private final JdbcTemplate jdbc;
    public IdempotencyRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record StoredRequest(String requestHash, String status, String responseBody) {}

    public boolean claim(Long companyId, String key, String hash) {
        // The generated primary key cannot collide; the other unique key is company/request_key.
        // DO NOTHING waits for a competing PostgreSQL transaction without aborting this one.
        return jdbc.update("""
                INSERT INTO idempotency_records(company_id, request_key, request_hash)
                VALUES (?, ?, ?) ON CONFLICT DO NOTHING
                """, companyId, key, hash) == 1;
    }

    public Optional<StoredRequest> find(Long companyId, String key) {
        return jdbc.query("""
                SELECT request_hash, status, response_body FROM idempotency_records
                WHERE company_id=? AND request_key=?
                """, (rs, row) -> new StoredRequest(rs.getString(1), rs.getString(2), rs.getString(3)),
                companyId, key).stream().findFirst();
    }

    public void complete(Long companyId, String key, String hash, Long transactionId, String response) {
        Integer count = jdbc.execute((ConnectionCallback<Integer>) connection -> {
            try (var statement = connection.prepareStatement("""
                    UPDATE idempotency_records SET status='COMPLETED', transaction_id=?, response_status=200,
                    response_body=CAST(? AS JSONB), completed_at=CURRENT_TIMESTAMP
                    WHERE company_id=? AND request_key=? AND request_hash=? AND status='PROCESSING'
                    """)) {
                statement.setLong(1, transactionId);
                // H2's JSON JDBC representation uses UTF-8 bytes; PostgreSQL accepts JSON text.
                if ("H2".equals(connection.getMetaData().getDatabaseProductName()))
                    statement.setBytes(2, response.getBytes(StandardCharsets.UTF_8));
                else statement.setString(2, response);
                statement.setLong(3, companyId); statement.setString(4, key); statement.setString(5, hash);
                return statement.executeUpdate();
            }
        });
        if (count == null || count != 1) throw new IllegalStateException("İstek sonucu kaydedilemedi.");
    }
}
