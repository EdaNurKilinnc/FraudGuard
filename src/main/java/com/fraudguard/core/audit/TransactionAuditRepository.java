package com.fraudguard.core.audit;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class TransactionAuditRepository {
    private final JdbcTemplate jdbc;

    public TransactionAuditRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // Audit must commit or roll back with the transaction that created the financial record.
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordCreated(Long companyId, Long transactionId) {
        jdbc.update("""
                INSERT INTO transaction_audit_events(company_id, transaction_id, event_type)
                VALUES (?, ?, 'TRANSACTION_CREATED')
                """, companyId, transactionId);
    }
}
