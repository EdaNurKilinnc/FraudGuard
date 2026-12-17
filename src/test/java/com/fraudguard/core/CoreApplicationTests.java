package com.fraudguard.core;

import org.junit.jupiter.api.Test;
import com.fraudguard.core.fraud.FraudAssessmentService;
import com.fraudguard.core.entity.FraudTransaction;
import com.fraudguard.core.entity.TransactionStatus;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.assertEquals;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.beans.factory.annotation.Autowired;

import javax.sql.DataSource;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
class CoreApplicationTests {

	@Autowired
	private DataSource dataSource;

	@Test
	void contextLoads() throws SQLException {
		try (var connection = dataSource.getConnection()) {
			assertTrue(connection.getMetaData().getURL().startsWith("jdbc:h2:mem:"),
					"Test context must use an in-memory H2 database");
		}
	}

	@Autowired
	private FraudAssessmentService assessmentService;

	@Test
	void springWiresTheActualRuleScoringAndDecisionEngines() {
		FraudTransaction transaction = new FraudTransaction();
		transaction.setAmount(new BigDecimal("100000.01"));

		var assessment = assessmentService.assess(transaction);

		assertEquals(100, assessment.riskScore());
		assertEquals(TransactionStatus.SUSPICIOUS, assessment.status());
		assertEquals(1, assessment.matchedRules().size());
		assertEquals("HIGH_AMOUNT", assessment.matchedRules().getFirst().code());
	}
}
