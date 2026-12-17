package com.fraudguard.core.integration;

import com.fraudguard.core.entity.Company;
import com.fraudguard.core.repository.CompanyRepository;
import com.fraudguard.core.service.CompanyApiKeyService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
class IdempotentTransactionIntegrationTest {
    @Autowired WebApplicationContext context;
    @Autowired CompanyRepository companies;
    @Autowired CompanyApiKeyService keys;
    @Autowired JdbcTemplate jdbc;
    @Autowired com.fraudguard.core.service.FraudDetectionService fraud;
    @Autowired com.fraudguard.core.audit.TransactionAuditRepository audit;
    MockMvc mvc;
    Long first;
    Long second;
    String firstKey;
    String secondKey;

    @DynamicPropertySource
    static void optionalNativeDatabase(DynamicPropertyRegistry registry) {
        String url = System.getenv("FRAUDGUARD_IDEMPOTENCY_TEST_URL");
        if (url == null) return;
        if (!url.matches("jdbc:postgresql://localhost:5432/fraudguard_test_idempotency_[0-9a-f]{12}"))
            throw new IllegalArgumentException("Only an isolated native test database is allowed");
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", () -> System.getenv("FRAUDGUARD_IDEMPOTENCY_TEST_USER"));
        registry.add("spring.datasource.password", () -> System.getenv("FRAUDGUARD_IDEMPOTENCY_TEST_PASSWORD"));
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }

    @BeforeEach void setUp() {
        first = companies.saveAndFlush(new Company("İdempotency Birinci Firma")).getId();
        second = companies.saveAndFlush(new Company("İdempotency İkinci Firma")).getId();
        firstKey = keys.issueKey(first); secondKey = keys.issueKey(second);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }
    @AfterEach void cleanUp() {
        try {
            // Every committed financial record needs exactly one matching, company-owned event.
            for (Long id : new Long[]{first, second}) {
                if (id == null) continue;
                long count = jdbc.queryForObject("SELECT COUNT(*) FROM transactions WHERE company_id=?", Long.class, id);
                assertEquals(count, auditCount(id));
                assertEquals(count, jdbc.queryForObject("""
                        SELECT COUNT(*) FROM transactions t JOIN transaction_audit_events a
                        ON a.transaction_id=t.id AND a.company_id=t.company_id
                        WHERE t.company_id=? AND a.event_type='TRANSACTION_CREATED' AND a.occurred_at IS NOT NULL
                        """, Long.class, id));
            }
        } finally {
            for (Long id : new Long[]{first, second}) {
                if (id == null) continue;
                jdbc.update("DELETE FROM idempotency_records WHERE company_id=?", id);
                jdbc.update("DELETE FROM transaction_audit_events WHERE company_id=?", id);
                jdbc.update("DELETE FROM transactions WHERE company_id=?", id);
                jdbc.update("DELETE FROM company_api_keys WHERE company_id=?", id);
                jdbc.update("DELETE FROM companies WHERE id=?", id);
            }
        }
    }
    MockHttpServletRequestBuilder request(String key, String amount) {
        return requestFor(firstKey, first, key, amount);
    }
    MockHttpServletRequestBuilder requestFor(String apiKey, Long companyId, String key, String amount) {
        var result = post("/api/v1/transactions/process").header("X-API-Key", apiKey)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"companyId":%d,"merchantId":"merchant","customerId":"customer","amount":%s}
                        """.formatted(companyId, amount));
        return key == null ? result : result.header("Idempotency-Key", key);
    }
    long transactions() { return jdbc.queryForObject("SELECT COUNT(*) FROM transactions WHERE company_id=?", Long.class, first); }
    long records() { return jdbc.queryForObject("SELECT COUNT(*) FROM idempotency_records WHERE company_id=?", Long.class, first); }
    long auditCount(Long companyId) { return jdbc.queryForObject("SELECT COUNT(*) FROM transaction_audit_events WHERE company_id=?", Long.class, companyId); }
    String process(String key, String amount) throws Exception {
        return mvc.perform(request(key, amount)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    @Test void replayReturnsTheExactOriginalDtoAndCreatesOnlyOneTransaction() throws Exception {
        String initial = process("order-1", "100000.01");
        String replay = process("order-1", "100000.01");
        assertEquals(initial, replay); assertEquals(1, transactions()); assertEquals(1, records());
        assertEquals("SUSPICIOUS", JsonPath.read(replay, "$.status"));
        assertEquals(100, ((Number)JsonPath.read(replay, "$.riskScore")).intValue());
        assertEquals("HIGH_AMOUNT", JsonPath.read(replay, "$.matchedRules[0].code"));
        assertEquals("COMPLETED", jdbc.queryForObject("SELECT status FROM idempotency_records WHERE company_id=?", String.class, first));
    }
    @Test void storedResponseIsReplayedWithoutReadingTheChangedTransaction() throws Exception {
        String initial = process("order-1", "100");
        jdbc.update("UPDATE transactions SET merchant_id='changed-after-processing' WHERE company_id=?", first);
        assertEquals(initial, process("order-1", "100"));
    }
    @Test void numericScaleAndJsonFieldOrderDoNotCreateDifferentRequests() throws Exception {
        String initial = process("order-1", "100");
        String replay = mvc.perform(post("/api/v1/transactions/process").header("X-API-Key", firstKey)
                .header("Idempotency-Key", "order-1").contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":100.00,\"customerId\":\"customer\",\"merchantId\":\"merchant\",\"companyId\":"+first+"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertEquals(initial, replay); assertEquals(1, transactions());
    }
    @Test void changedAmountReturns409WithoutAnotherTransaction() throws Exception {
        process("order-1", "100");
        mvc.perform(request("order-1", "101")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409)).andExpect(jsonPath("$.message").isNotEmpty());
        assertEquals(1, transactions());
    }
    @Test void changedIdentifierReturns409() throws Exception {
        process("order-1", "100");
        mvc.perform(request("order-1", "100").content("{\"companyId\":"+first+",\"merchantId\":\"other\",\"customerId\":\"customer\",\"amount\":100}"))
                .andExpect(status().isConflict());
        assertEquals(1, transactions());
    }
    @Test void sameKeyInDifferentCompaniesCreatesIndependentResults() throws Exception {
        String a = process("order-1", "100");
        String b = mvc.perform(requestFor(secondKey, second, "order-1", "200")).andExpect(status().isOk())
                .andExpect(jsonPath("$.companyId").value(second)).andReturn().getResponse().getContentAsString();
        assertNotEquals(JsonPath.<Number>read(a,"$.id").longValue(), JsonPath.<Number>read(b,"$.id").longValue());
        assertEquals(1, transactions());
    }
    @Test void differentKeysAndMissingKeysPreserveIndependentProcessing() throws Exception {
        process("order-1", "100"); process("order-2", "100"); process(null, "100"); process(null, "100");
        assertEquals(4, transactions()); assertEquals(2, records());
    }
    @ParameterizedTest @ValueSource(strings = {"", " ", " padded ", "bad/key", "key,value", "ğ"})
    void invalidHeaderReturns400WithoutAnyRecords(String key) throws Exception {
        mvc.perform(request(key,"100")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
        assertEquals(0, transactions()); assertEquals(0, records());
    }
    @Test void duplicateHeadersAreRejected() throws Exception {
        mvc.perform(request("first", "100").header("Idempotency-Key", "second"))
                .andExpect(status().isBadRequest());
        assertEquals(0, records());
    }
    @Test void keyLengthBoundaryIsEnforced() throws Exception {
        process("k".repeat(128), "100");
        mvc.perform(request("k".repeat(129), "100")).andExpect(status().isBadRequest());
        assertEquals(1, transactions());
    }
    @Test void invalidPayloadDoesNotReserveKeyAndCanBeCorrected() throws Exception {
        mvc.perform(request("order-1", "0")).andExpect(status().isBadRequest());
        assertEquals(0, records()); process("order-1", "100"); assertEquals(1, transactions());
    }
    @Test void foreignCompanyBodyIsRejectedBeforeIdempotency() throws Exception {
        mvc.perform(requestFor(firstKey, second, "order-1", "100")).andExpect(status().isForbidden());
        assertEquals(0, records());
    }
    @Test void failedAuthenticationCannotReserveAKey() throws Exception {
        mvc.perform(request("order-1", "100").header("X-API-Key", "invalid"))
                .andExpect(status().isUnauthorized());
        assertEquals(0, records());
    }
    @Test void committedProcessingReservationReturnsConflict() throws Exception {
        var input = new com.fraudguard.core.entity.FraudTransaction();
        input.setMerchantId("merchant"); input.setCustomerId("customer"); input.setAmount(new java.math.BigDecimal("100"));
        String hash = new com.fraudguard.core.idempotency.TransactionRequestFingerprint().calculate(first, input);
        jdbc.update("INSERT INTO idempotency_records(company_id,request_key,request_hash) VALUES (?, 'order-1', ?)",first,hash);
        mvc.perform(request("order-1", "100")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("İstek halen işleniyor; yeniden deneyin."));
        assertEquals(0, transactions());
    }
    @Test void simultaneousIdenticalRequestsProduceOneCommittedResult() throws Exception {
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<MockHttpServletResponse> task = () -> { start.await(); return mvc.perform(request("parallel-key", "100")).andReturn().getResponse(); };
            var a=pool.submit(task); var b=pool.submit(task); start.countDown();
            var firstResponse=a.get(25,TimeUnit.SECONDS); var secondResponse=b.get(25,TimeUnit.SECONDS);
            assertEquals(200, firstResponse.getStatus()); assertEquals(200, secondResponse.getStatus());
            assertEquals(firstResponse.getContentAsString(),secondResponse.getContentAsString());
        }
        assertEquals(1, transactions()); assertEquals(1, records());
    }
    @Test void simultaneousDifferentPayloadsProduceOneSuccessAndOneConflict() throws Exception {
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> { start.await(); return mvc.perform(request("parallel-key", "100")).andReturn().getResponse(); });
            var b = pool.submit(() -> { start.await(); return mvc.perform(request("parallel-key", "200")).andReturn().getResponse(); });
            start.countDown();
            var statuses = java.util.stream.Stream.of(a.get(25,TimeUnit.SECONDS).getStatus(),
                    b.get(25,TimeUnit.SECONDS).getStatus()).sorted().toList();
            assertEquals(java.util.List.of(200,409), statuses);
        }
        assertEquals(1, transactions()); assertEquals(1, records());
    }
    @Test void failureWhileSavingResponseRollsBackTransactionAndKeyThenAllowsRetry() throws Exception {
        String constraint="fail_complete_"+first;
        jdbc.execute("ALTER TABLE idempotency_records ADD CONSTRAINT "+constraint+
                " CHECK(company_id<>"+first+" OR request_key<>'retry-key' OR status<>'COMPLETED')");
        try {
            assertThrows(Exception.class, () -> process("retry-key", "100"));
            assertEquals(0, transactions()); assertEquals(0, records());
            assertEquals(0, auditCount(first));
        } finally { jdbc.execute("ALTER TABLE idempotency_records DROP CONSTRAINT "+constraint); }
        process("retry-key", "100"); assertEquals(1, transactions()); assertEquals(1, records());
        assertEquals(1, auditCount(first));
    }

    @Test void auditMetadataIsPreservedOnReplayAndReadRequests() throws Exception {
        String body = process("audited-key", "100");
        long transactionId = JsonPath.<Number>read(body, "$.id").longValue();
        var original = auditRow(transactionId);
        assertEquals(first.longValue(), original.companyId());
        assertEquals(transactionId, original.transactionId());
        assertEquals("TRANSACTION_CREATED", original.eventType());
        assertNotNull(original.occurredAt());
        assertEquals(body, process("audited-key", "100"));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/transactions/"+transactionId)
                .header("X-API-Key", firstKey)).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(transactionId));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/transactions")
                .header("X-API-Key", firstKey)).andExpect(status().isOk());
        assertEquals(original, auditRow(transactionId));
        assertEquals(1, auditCount(first));
        assertEquals(0, auditCount(second));
    }

    @ParameterizedTest @NullSource @ValueSource(strings = {"audit-retry"})
    void auditFailureRollsBackEverythingAndRetrySucceeds(String key) throws Exception {
        String constraint = "fail_audit_"+first;
        jdbc.execute("ALTER TABLE transaction_audit_events ADD CONSTRAINT "+constraint+" CHECK(company_id<>"+first+")");
        try {
            assertThrows(Exception.class, () -> process(key, "100"));
            assertEquals(0, transactions()); assertEquals(0, records()); assertEquals(0, auditCount(first));
        } finally { jdbc.execute("ALTER TABLE transaction_audit_events DROP CONSTRAINT "+constraint); }
        process(key, "100");
        assertEquals(1, transactions()); assertEquals(key == null ? 0 : 1, records()); assertEquals(1, auditCount(first));
    }

    @Test void directServiceCallAlsoRollsBackWhenAuditFails() {
        var input = new com.fraudguard.core.entity.FraudTransaction();
        input.setMerchantId("direct"); input.setCustomerId("direct"); input.setAmount(new java.math.BigDecimal("100"));
        String constraint = "fail_direct_audit_"+first;
        jdbc.execute("ALTER TABLE transaction_audit_events ADD CONSTRAINT "+constraint+" CHECK(company_id<>"+first+")");
        try {
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> fraud.processTransaction(input, first));
            assertEquals(0, transactions()); assertEquals(0, auditCount(first));
        } finally { jdbc.execute("ALTER TABLE transaction_audit_events DROP CONSTRAINT "+constraint); }
        var retry = new com.fraudguard.core.entity.FraudTransaction();
        retry.setMerchantId("direct"); retry.setCustomerId("direct"); retry.setAmount(new java.math.BigDecimal("100"));
        assertNotNull(fraud.processTransaction(retry, first).getId());
        assertEquals(1, transactions()); assertEquals(1, auditCount(first));
    }

    @Test void auditCannotBeWrittenOutsideAnExistingTransaction() {
        assertThrows(org.springframework.transaction.IllegalTransactionStateException.class,
                () -> audit.recordCreated(first, 999L));
        assertEquals(0, auditCount(first));
    }

    record AuditRow(long id, long companyId, long transactionId, String eventType, java.time.OffsetDateTime occurredAt) {}

    AuditRow auditRow(long transactionId) {
        return jdbc.queryForObject("""
                SELECT id, company_id, transaction_id, event_type, occurred_at
                FROM transaction_audit_events WHERE transaction_id=?
                """, (rs, row) -> new AuditRow(rs.getLong(1), rs.getLong(2), rs.getLong(3),
                rs.getString(4), rs.getObject(5, java.time.OffsetDateTime.class)), transactionId);
    }
}
