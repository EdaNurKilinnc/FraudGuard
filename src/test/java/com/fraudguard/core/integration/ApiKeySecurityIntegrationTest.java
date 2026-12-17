package com.fraudguard.core.integration;

import com.fraudguard.core.entity.Company;
import com.fraudguard.core.repository.CompanyApiKeyRepository;
import com.fraudguard.core.repository.CompanyRepository;
import com.fraudguard.core.security.ApiKeyAuthenticationFilter;
import com.fraudguard.core.security.ApiKeyGenerator;
import com.fraudguard.core.service.CompanyApiKeyService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.aMapWithSize;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ApiKeySecurityIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private CompanyRepository companies;

    @Autowired
    private CompanyApiKeyRepository keys;

    @Autowired
    private CompanyApiKeyService keyService;

    @Autowired
    private ApiKeyGenerator generator;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mvc;
    private Long companyId;
    private String rawKey;

    @BeforeEach
    void setUp() {
        Company company = companies.saveAndFlush(new Company("Güvenlik Test Firması"));
        companyId = company.getId();
        rawKey = keyService.issueKey(companyId);
        entityManager.flush();
        entityManager.clear();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void missingKeyOnGetReturnsJson401() throws Exception {
        unauthorized(get("/api/v1/transactions"));
    }

    @Test
    void missingKeyOnPostReturns401BeforeBusinessProcessing() throws Exception {
        unauthorized(transactionRequest("100"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "not-an-api-key"})
    void invalidKeyReturnsGenericJson401(String key) throws Exception {
        unauthorized(get("/api/v1/transactions").header(ApiKeyAuthenticationFilter.HEADER_NAME, key));
    }

    @Test
    void unknownWellFormedKeyReturnsGenericJson401() throws Exception {
        unauthorized(get("/api/v1/transactions")
                .header(ApiKeyAuthenticationFilter.HEADER_NAME, generator.generate()));
    }

    @Test
    void revokedKeyReturnsGenericJson401() throws Exception {
        keys.findByKeyHash(generator.hash(rawKey)).orElseThrow().revoke();
        keys.flush();
        entityManager.clear();

        unauthorized(get("/api/v1/transactions").header(ApiKeyAuthenticationFilter.HEADER_NAME, rawKey));
    }

    @Test
    void inactiveCompanyReturnsGenericJson401EvenWithActiveKey() throws Exception {
        jdbc.update("UPDATE companies SET active = false WHERE id = ?", companyId);
        entityManager.clear();

        unauthorized(get("/api/v1/transactions").header(ApiKeyAuthenticationFilter.HEADER_NAME, rawKey));
    }

    @Test
    void validKeyReturnsNormalPaginationJson() throws Exception {
        mvc.perform(get("/api/v1/transactions").header(ApiKeyAuthenticationFilter.HEADER_NAME, rawKey))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", aMapWithSize(5)))
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
    }

    @ParameterizedTest
    @CsvSource({"100, 0, APPROVED, 0", "100000.01, 100, SUSPICIOUS, 1"})
    void validKeyPreservesPostAnalysisAndResponse(String amount, int score, String decision, int matches)
            throws Exception {
        mvc.perform(transactionRequest(amount).header(ApiKeyAuthenticationFilter.HEADER_NAME, rawKey))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", aMapWithSize(10)))
                .andExpect(jsonPath("$.companyId").value(companyId.intValue()))
                .andExpect(jsonPath("$.merchantId").value("secured-merchant"))
                .andExpect(jsonPath("$.customerId").value("secured-customer"))
                .andExpect(jsonPath("$.amount").value(Double.parseDouble(amount)))
                .andExpect(jsonPath("$.status").value(decision))
                .andExpect(jsonPath("$.riskScore").value(score))
                .andExpect(jsonPath("$.assessmentVersion").value("rules-v1"))
                .andExpect(jsonPath("$.matchedRules.length()").value(matches))
                .andExpect(jsonPath("$.keyHash").doesNotExist());
    }

    @Test
    void validKeyPreservesDtoValidationJson400() throws Exception {
        mvc.perform(transactionRequest("0").header(ApiKeyAuthenticationFilter.HEADER_NAME, rawKey))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Gönderilen işlem bilgileri geçersiz."))
                .andExpect(jsonPath("$.errors.amount").value("İşlem tutarı sıfırdan büyük olmalıdır."));
    }

    @Test
    void validKeyPreservesNotFoundJson404() throws Exception {
        mvc.perform(get("/api/v1/transactions/{id}", Long.MAX_VALUE)
                        .header(ApiKeyAuthenticationFilter.HEADER_NAME, rawKey))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$", aMapWithSize(2)))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("İşlem bulunamadı. ID: " + Long.MAX_VALUE));
    }

    @ParameterizedTest
    @CsvSource({"page, -1", "size, 0", "size, 101", "page, abc", "size, abc"})
    void validKeyPreservesPaginationParameterJson400(String parameter, String value) throws Exception {
        mvc.perform(get("/api/v1/transactions").param(parameter, value)
                        .header(ApiKeyAuthenticationFilter.HEADER_NAME, rawKey))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    void validCompanyKeyCannotAccessUnpermittedPaths() throws Exception {
        mvc.perform(get("/api/v1/admin").header(ApiKeyAuthenticationFilter.HEADER_NAME, rawKey))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", aMapWithSize(2)))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("Bu işlem için yetkiniz yok."));
    }

    @Test
    void authenticationDoesNotPersistToTheNextRequestOrCreateSessionCookie() throws Exception {
        var result = mvc.perform(get("/api/v1/transactions")
                        .header(ApiKeyAuthenticationFilter.HEADER_NAME, rawKey))
                .andExpect(status().isOk())
                .andExpect(cookie().doesNotExist("JSESSIONID"))
                .andReturn();
        assertNull(result.getRequest().getSession(false));

        unauthorized(get("/api/v1/transactions"));
    }

    @Test
    void ambiguousDuplicateKeyHeadersAreRejected() throws Exception {
        unauthorized(get("/api/v1/transactions")
                .header(ApiKeyAuthenticationFilter.HEADER_NAME, rawKey, generator.generate()));
    }

    @Test
    void basicAuthenticationCannotReplaceTheApiKey() throws Exception {
        unauthorized(get("/api/v1/transactions")
                .header(HttpHeaders.AUTHORIZATION, "Basic dXNlcjpwYXNz"));
    }

    @Test
    void whitespaceIsNotSilentlyRemovedFromCredentials() throws Exception {
        unauthorized(get("/api/v1/transactions")
                .header(ApiKeyAuthenticationFilter.HEADER_NAME, " " + rawKey));
    }

    private MockHttpServletRequestBuilder transactionRequest(String amount) {
        return post("/api/v1/transactions/process")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"companyId":%d,"merchantId":"secured-merchant","customerId":"secured-customer","amount":%s}
                        """.formatted(companyId, amount));
    }

    private ResultActions unauthorized(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request)
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "ApiKey realm=\"FraudGuard\""))
                .andExpect(jsonPath("$", aMapWithSize(2)))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("API anahtarı eksik veya geçersiz."));
    }
}
