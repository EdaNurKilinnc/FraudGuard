package com.fraudguard.core.integration;

import com.fraudguard.core.entity.Company;
import com.fraudguard.core.repository.CompanyRepository;
import com.fraudguard.core.repository.FraudTransactionRepository;
import com.fraudguard.core.security.ApiKeyAuthenticationFilter;
import com.fraudguard.core.service.CompanyApiKeyService;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.aMapWithSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class CompanyIsolationIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private CompanyRepository companies;

    @Autowired
    private CompanyApiKeyService keyService;

    @Autowired
    private FraudTransactionRepository transactions;

    @Autowired
    private EntityManager entityManager;

    private MockMvc mvc;
    private Long firstCompanyId;
    private Long secondCompanyId;
    private String firstKey;
    private String secondKey;

    @BeforeEach
    void setUp() {
        firstCompanyId = companies.saveAndFlush(new Company("İzolasyon Birinci Firma")).getId();
        secondCompanyId = companies.saveAndFlush(new Company("İzolasyon İkinci Firma")).getId();
        firstKey = keyService.issueKey(firstCompanyId);
        secondKey = keyService.issueKey(secondCompanyId);
        entityManager.flush();
        entityManager.clear();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void eachCompanyCanCreateAndReadItsOwnTransactionWithTheExistingFraudRules() throws Exception {
        long firstId = create(firstKey, firstCompanyId, "100");
        long secondId = create(secondKey, secondCompanyId, "100000.01");

        read(firstKey, firstId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", aMapWithSize(10)))
                .andExpect(jsonPath("$.id").value(firstId))
                .andExpect(jsonPath("$.companyId").value(firstCompanyId))
                .andExpect(jsonPath("$.merchantId").value("shared-merchant"))
                .andExpect(jsonPath("$.customerId").value("shared-customer"))
                .andExpect(jsonPath("$.amount").value(100))
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.riskScore").value(0));
        read(secondKey, secondId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.companyId").value(secondCompanyId))
                .andExpect(jsonPath("$.amount").value(100000.01))
                .andExpect(jsonPath("$.status").value("SUSPICIOUS"))
                .andExpect(jsonPath("$.riskScore").value(100))
                .andExpect(jsonPath("$.matchedRules[0].code").value("HIGH_AMOUNT"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void cannotReadAnotherCompanyTransactionEvenWhenItsIdIsKnown(boolean firstIsOwner) throws Exception {
        String ownerKey = firstIsOwner ? firstKey : secondKey;
        Long ownerId = firstIsOwner ? firstCompanyId : secondCompanyId;
        String otherKey = firstIsOwner ? secondKey : firstKey;
        long id = create(ownerKey, ownerId, "100");

        read(otherKey, id)
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", aMapWithSize(2)))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("İşlem bulunamadı. ID: " + id));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void cannotCreateTransactionForAnotherCompanyByChangingTheBody(boolean useFirstKey) throws Exception {
        long before = transactions.count();
        String key = useFirstKey ? firstKey : secondKey;
        Long forgedCompanyId = useFirstKey ? secondCompanyId : firstCompanyId;

        createRequest(key, forgedCompanyId, "100")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$", aMapWithSize(2)))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("Bu işlem için yetkiniz yok."));

        assertEquals(before, transactions.count());
    }

    @Test
    void unknownCompanyInBodyUsesTheSameForbiddenResponseAndDoesNotInsert() throws Exception {
        long before = transactions.count();

        createRequest(firstKey, Long.MAX_VALUE, "100")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("Bu işlem için yetkiniz yok."));

        assertEquals(before, transactions.count());
    }

    @Test
    void paginationFiltersBeforePagingAndKeepsCountsAndDescendingOrderCompanyScoped() throws Exception {
        long firstOldest = create(firstKey, firstCompanyId, "100");
        long secondOldest = create(secondKey, secondCompanyId, "100");
        long firstMiddle = create(firstKey, firstCompanyId, "100000.01");
        long secondNewest = create(secondKey, secondCompanyId, "100");
        long firstNewest = create(firstKey, firstCompanyId, "100");

        page(firstKey, 0, 2)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].id").value(firstNewest))
                .andExpect(jsonPath("$.content[1].id").value(firstMiddle))
                .andExpect(jsonPath("$.content[0].companyId").value(firstCompanyId))
                .andExpect(jsonPath("$.content[1].companyId").value(firstCompanyId))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2));
        page(firstKey, 1, 2)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(firstOldest))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2));
        page(firstKey, 2, 2)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2));
        page(secondKey, 0, 2)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].id").value(secondNewest))
                .andExpect(jsonPath("$.content[1].id").value(secondOldest))
                .andExpect(jsonPath("$.content[0].companyId").value(secondCompanyId))
                .andExpect(jsonPath("$.content[1].companyId").value(secondCompanyId))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(1));
    }

    @Test
    void companyWithNoTransactionsGetsEmptyDefaultPageDespiteOtherCompanyRecords() throws Exception {
        create(firstKey, firstCompanyId, "100");

        mvc.perform(get("/api/v1/transactions").header(ApiKeyAuthenticationFilter.HEADER_NAME, secondKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
    }

    @Test
    void queryParametersAndExtraHeadersCannotSelectAnotherCompany() throws Exception {
        long firstId = create(firstKey, firstCompanyId, "100");
        long secondId = create(secondKey, secondCompanyId, "100");

        mvc.perform(get("/api/v1/transactions")
                        .param("companyId", secondCompanyId.toString())
                        .header("X-Company-ID", secondCompanyId)
                        .header(ApiKeyAuthenticationFilter.HEADER_NAME, firstKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(firstId))
                .andExpect(jsonPath("$.content[0].companyId").value(firstCompanyId))
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/v1/transactions/{id}", secondId)
                        .param("companyId", secondCompanyId.toString())
                        .header("X-Company-ID", secondCompanyId)
                        .header(ApiKeyAuthenticationFilter.HEADER_NAME, firstKey))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void anotherKeyForTheSameCompanyCanReadItsRecords() throws Exception {
        long id = create(firstKey, firstCompanyId, "100");
        String anotherKey = keyService.issueKey(firstCompanyId);
        entityManager.flush();
        entityManager.clear();

        read(anotherKey, id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.companyId").value(firstCompanyId));
    }

    private long create(String key, Long companyId, String amount) throws Exception {
        String body = createRequest(key, companyId, amount)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.companyId").value(companyId))
                .andReturn().getResponse().getContentAsString();
        Number id = JsonPath.read(body, "$.id");
        return id.longValue();
    }

    private ResultActions createRequest(String key, Long companyId, String amount) throws Exception {
        return mvc.perform(post("/api/v1/transactions/process")
                .header(ApiKeyAuthenticationFilter.HEADER_NAME, key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"companyId":%d,"merchantId":"shared-merchant","customerId":"shared-customer","amount":%s}
                        """.formatted(companyId, amount)));
    }

    private ResultActions read(String key, long id) throws Exception {
        return mvc.perform(get("/api/v1/transactions/{id}", id)
                .header(ApiKeyAuthenticationFilter.HEADER_NAME, key));
    }

    private ResultActions page(String key, int page, int size) throws Exception {
        return mvc.perform(get("/api/v1/transactions")
                .header(ApiKeyAuthenticationFilter.HEADER_NAME, key)
                .param("page", Integer.toString(page)).param("size", Integer.toString(size)));
    }
}
