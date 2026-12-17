INSERT INTO companies (name) VALUES ('FraudGuard Demo');
INSERT INTO companies (name) VALUES ('İkinci Test Firması');

ALTER TABLE transactions ADD COLUMN company_id BIGINT;

UPDATE transactions
SET company_id = (SELECT id FROM companies WHERE name = 'FraudGuard Demo');

ALTER TABLE transactions ALTER COLUMN company_id SET NOT NULL;
ALTER TABLE transactions ADD CONSTRAINT transactions_company_fk
    FOREIGN KEY (company_id) REFERENCES companies (id);

CREATE INDEX transactions_company_id_id_idx ON transactions (company_id, id DESC);
