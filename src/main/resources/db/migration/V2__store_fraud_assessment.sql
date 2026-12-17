ALTER TABLE transactions ADD COLUMN risk_score INTEGER;
ALTER TABLE transactions ADD COLUMN assessment_version VARCHAR(64);
ALTER TABLE transactions ADD COLUMN matched_rules JSONB;

ALTER TABLE transactions ADD CONSTRAINT transactions_assessment_complete CHECK (
    (risk_score IS NULL AND assessment_version IS NULL AND matched_rules IS NULL)
    OR
    (risk_score IS NOT NULL AND assessment_version IS NOT NULL AND matched_rules IS NOT NULL
        AND risk_score BETWEEN 0 AND 100)
);
