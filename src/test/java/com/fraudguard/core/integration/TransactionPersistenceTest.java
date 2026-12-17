package com.fraudguard.core.integration;

import com.fraudguard.core.repository.CompanyApiKeyRepository;
import com.fraudguard.core.security.ApiKeyAuthenticationFilter;
import com.fraudguard.core.security.ApiKeyGenerator;
import com.fraudguard.core.service.CompanyApiKeyService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;
import java.util.ArrayList;
import java.util.List;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
class TransactionPersistenceTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private CompanyApiKeyService apiKeyService;

    @Autowired
    private CompanyApiKeyRepository apiKeys;

    @Autowired
    private ApiKeyGenerator apiKeyGenerator;

    private MockMvc mvc;
    private final List<Long> testKeyIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        String rawKey = issueTestKey(1L);
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .defaultRequest(get("/").header(ApiKeyAuthenticationFilter.HEADER_NAME, rawKey))
                .build();
    }

    @AfterEach
    void removeTestKey() {
        if (!testKeyIds.isEmpty()) {
            apiKeys.deleteAllById(testKeyIds);
        }
    }

    @ParameterizedTest
    @CsvSource({"100, 0, APPROVED, 0", "100000.01, 100, SUSPICIOUS, 1"})
    void postAndGetRoundTripAssessment(String amount, int score, String decision, int matches)
            throws Exception {
        String body = mvc.perform(post("/api/v1/transactions/process")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"companyId":1,"merchantId":"roundtrip","customerId":"test","amount":%s}
                                """.formatted(amount)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.riskScore").value(score))
                .andExpect(jsonPath("$.assessmentVersion").value("rules-v1"))
                .andExpect(jsonPath("$.status").value(decision))
                .andExpect(jsonPath("$.matchedRules.length()").value(matches))
                .andReturn().getResponse().getContentAsString();
        Number id = JsonPath.read(body, "$.id");

        var response = mvc.perform(get("/api/v1/transactions/{id}", id.longValue()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.riskScore").value(score))
                .andExpect(jsonPath("$.assessmentVersion").value("rules-v1"))
                .andExpect(jsonPath("$.status").value(decision))
                .andExpect(jsonPath("$.matchedRules.length()").value(matches));
        if (matches > 0) {
            response.andExpect(jsonPath("$.matchedRules[0].code").value("HIGH_AMOUNT"))
                    .andExpect(jsonPath("$.matchedRules[0].score").value(100))
                    .andExpect(jsonPath("$.matchedRules[0].reason")
                            .value("İşlem tutarı 100.000 sınırını aşıyor."));
        }
        assertEquals(score, jdbc.queryForObject(
                "SELECT risk_score FROM transactions WHERE id = ?", Integer.class, id.longValue()));
    }

    @Test
    void legacyTransactionKeepsItsHistoricalDecisionAndUnknownAssessment() throws Exception {
        String merchant = "legacy-" + UUID.randomUUID();
        jdbc.update("INSERT INTO transactions(company_id, merchant_id, customer_id, amount, status) VALUES (1, ?, ?, ?, ?)",
                merchant, "legacy-customer", 150000, "APPROVED");
        Long id = jdbc.queryForObject("SELECT id FROM transactions WHERE merchant_id = ?", Long.class, merchant);

        mvc.perform(get("/api/v1/transactions/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value(150000))
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.riskScore").value(nullValue()))
                .andExpect(jsonPath("$.assessmentVersion").value(nullValue()))
                .andExpect(jsonPath("$.matchedRules").value(nullValue()));
    }

    @Test
    void paginationReturnsStoredAssessmentInDescendingIdOrder() throws Exception {
        Number first = createTransaction();
        Number second = createTransaction();

        mvc.perform(get("/api/v1/transactions").param("page", "0").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(second.intValue()))
                .andExpect(jsonPath("$.content[1].id").value(first.intValue()))
                .andExpect(jsonPath("$.content[0].riskScore").value(100))
                .andExpect(jsonPath("$.content[0].assessmentVersion").value("rules-v1"))
                .andExpect(jsonPath("$.content[0].matchedRules[0].code").value("HIGH_AMOUNT"));
    }

    @Test
    void storesSelectedSecondCompanyAndReturnsItsId() throws Exception {
        String secondCompanyKey = issueTestKey(2L);
        String body = mvc.perform(post("/api/v1/transactions/process")
                        .header(ApiKeyAuthenticationFilter.HEADER_NAME, secondCompanyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"companyId":2,"merchantId":"second-merchant","customerId":"test","amount":100}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.companyId").value(2))
                .andReturn().getResponse().getContentAsString();
        Number id = JsonPath.read(body, "$.id");

        mvc.perform(get("/api/v1/transactions/{id}", id.longValue())
                        .header(ApiKeyAuthenticationFilter.HEADER_NAME, secondCompanyKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.companyId").value(2));
        assertEquals(2L, jdbc.queryForObject(
                "SELECT company_id FROM transactions WHERE id = ?", Long.class, id.longValue()));
    }

    @Test
    void forgedCompanyIdDoesNotInsertTransaction() throws Exception {
        Long before = jdbc.queryForObject("SELECT COUNT(*) FROM transactions", Long.class);
        mvc.perform(post("/api/v1/transactions/process")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"companyId":999999,"merchantId":"test","customerId":"test","amount":100}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("Bu işlem için yetkiniz yok."));
        assertEquals(before, jdbc.queryForObject("SELECT COUNT(*) FROM transactions", Long.class));
    }

    @Test
    void databaseRejectsAnUnknownCompanyEvenWhenApiIsBypassed() {
        var error = assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update("""
                        INSERT INTO transactions(company_id, merchant_id, customer_id, amount)
                        VALUES (999999, 'test', 'test', 100)
                        """));
        assertTrue(error.getMostSpecificCause().getMessage()
                .toLowerCase(java.util.Locale.ROOT).contains("transactions_company_fk"));
    }

    private String issueTestKey(Long companyId) {
        String rawKey = apiKeyService.issueKey(companyId);
        testKeyIds.add(apiKeys.findByKeyHash(apiKeyGenerator.hash(rawKey)).orElseThrow().getId());
        return rawKey;
    }

    private Number createTransaction() throws Exception {
        String body = mvc.perform(post("/api/v1/transactions/process")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"companyId":1,"merchantId":"pagination","customerId":"test","amount":150000}
                                """))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }
}
