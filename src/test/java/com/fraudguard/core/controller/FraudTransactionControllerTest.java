package com.fraudguard.core.controller;

import com.fraudguard.core.entity.FraudTransaction;
import com.fraudguard.core.audit.TransactionAuditRepository;
import com.fraudguard.core.entity.Company;
import com.fraudguard.core.repository.CompanyRepository;
import com.fraudguard.core.entity.TransactionStatus;
import com.fraudguard.core.fraud.FraudRuleEngine;
import com.fraudguard.core.fraud.FraudAssessmentService;
import com.fraudguard.core.fraud.RiskScoringEngine;
import com.fraudguard.core.fraud.DecisionEngine;
import com.fraudguard.core.fraud.HighAmountRule;
import com.fraudguard.core.exception.GlobalExceptionHandler;
import com.fraudguard.core.repository.FraudTransactionRepository;
import com.fraudguard.core.service.FraudDetectionService;
import com.fraudguard.core.security.CompanyPrincipal;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.List;

import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.any;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class FraudTransactionControllerTest {

    private FraudTransactionRepository repository;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(new CompanyPrincipal(1L), null,
                        List.of(new SimpleGrantedAuthority("ROLE_COMPANY"))));
        repository = mock(FraudTransactionRepository.class);
        FraudDetectionService service = new FraudDetectionService(
                repository, new FraudAssessmentService(
                        new FraudRuleEngine(List.of(new HighAmountRule())),
                        new RiskScoringEngine(), new DecisionEngine()), companyRepositoryWithDemo(), mock(TransactionAuditRepository.class));
        var processing = new com.fraudguard.core.idempotency.IdempotentTransactionService(service,
                mock(com.fraudguard.core.idempotency.IdempotencyRepository.class),
                new com.fraudguard.core.idempotency.TransactionRequestFingerprint(),
                new tools.jackson.databind.ObjectMapper());
        mockMvc = MockMvcBuilders.standaloneSetup(new FraudTransactionController(service, processing))
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void getTransactionByIdReturnsResponseDtoWhenFound() throws Exception {
        FraudTransaction transaction = new FraudTransaction();
        transaction.setId(42L);
        Company company = mock(Company.class);
        when(company.getId()).thenReturn(1L);
        transaction.setCompany(company);
        transaction.setMerchantId("merchant-1");
        transaction.setCustomerId("customer-2");
        transaction.setAmount(new BigDecimal("125000.50"));
        transaction.setTransactionDate(LocalDateTime.of(2026, 11, 5, 12, 30, 15));
        transaction.setStatus(TransactionStatus.SUSPICIOUS);
        when(repository.findByIdAndCompany_Id(42L, 1L)).thenReturn(Optional.of(transaction));

        mockMvc.perform(get("/api/v1/transactions/{id}", 42L))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", aMapWithSize(10)))
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.companyId").value(1))
                .andExpect(jsonPath("$.merchantId").value("merchant-1"))
                .andExpect(jsonPath("$.customerId").value("customer-2"))
                .andExpect(jsonPath("$.amount").value(125000.50))
                .andExpect(jsonPath("$.transactionDate").value("2026-11-05T12:30:15"))
                .andExpect(jsonPath("$.status").value("SUSPICIOUS"))
                .andExpect(jsonPath("$.riskScore").value(nullValue()))
                .andExpect(jsonPath("$.assessmentVersion").value(nullValue()))
                .andExpect(jsonPath("$.matchedRules").value(nullValue()));

        verify(repository).findByIdAndCompany_Id(42L, 1L);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void getTransactionByIdReturns404WhenNotFound() throws Exception {
        when(repository.findByIdAndCompany_Id(999L, 1L)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/transactions/{id}", 999L))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", aMapWithSize(2)))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("İşlem bulunamadı. ID: 999"));

        verify(repository).findByIdAndCompany_Id(999L, 1L);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void getTransactionsReturnsDtoContentAndPageMetadata() throws Exception {
        PageRequest pageable = PageRequest.of(1, 2, Sort.by(Sort.Direction.DESC, "id"));
        FraudTransaction newer = transaction(8L);
        FraudTransaction older = transaction(7L);
        when(repository.findAllByCompany_Id(1L, pageable))
                .thenReturn(new PageImpl<>(List.of(newer, older), pageable, 9));

        mockMvc.perform(get("/api/v1/transactions").param("page", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", aMapWithSize(5)))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0]", aMapWithSize(10)))
                .andExpect(jsonPath("$.content[0].id").value(8))
                .andExpect(jsonPath("$.content[1].id").value(7))
                .andExpect(jsonPath("$.content[0].merchantId").value("merchant-1"))
                .andExpect(jsonPath("$.content[0].customerId").value("customer-2"))
                .andExpect(jsonPath("$.content[0].amount").value(150.25))
                .andExpect(jsonPath("$.content[0].transactionDate").value("2026-11-05T12:30:15"))
                .andExpect(jsonPath("$.content[0].status").value("APPROVED"))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(9))
                .andExpect(jsonPath("$.totalPages").value(5));

        verify(repository).findAllByCompany_Id(1L, pageable);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void getTransactionsUsesDefaultPageSizeAndDescendingIdSort() throws Exception {
        PageRequest pageable = PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "id"));
        List<FraudTransaction> transactions = List.of(transaction(2L), transaction(1L));
        when(repository.findAllByCompany_Id(1L, pageable))
                .thenReturn(new PageImpl<>(transactions, pageable, 2));

        mockMvc.perform(get("/api/v1/transactions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(2))
                .andExpect(jsonPath("$.content[1].id").value(1))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(1));

        verify(repository).findAllByCompany_Id(1L, pageable);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void getTransactionsReturnsEmptyPage() throws Exception {
        PageRequest pageable = PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "id"));
        when(repository.findAllByCompany_Id(1L, pageable)).thenReturn(Page.empty(pageable));

        mockMvc.perform(get("/api/v1/transactions").param("page", "0").param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", aMapWithSize(5)))
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));

        verify(repository).findAllByCompany_Id(1L, pageable);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void getTransactionsAcceptsMaximumSize() throws Exception {
        PageRequest pageable = PageRequest.of(0, 100, Sort.by(Sort.Direction.DESC, "id"));
        when(repository.findAllByCompany_Id(1L, pageable)).thenReturn(Page.empty(pageable));

        mockMvc.perform(get("/api/v1/transactions").param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(100));

        verify(repository).findAllByCompany_Id(1L, pageable);
        verifyNoMoreInteractions(repository);
    }

    @ParameterizedTest
    @CsvSource({
            "page, -1, Sayfa numarası sıfır veya daha büyük olmalıdır.",
            "size, 0, Sayfa boyutu 1 ile 100 arasında olmalıdır.",
            "size, -1, Sayfa boyutu 1 ile 100 arasında olmalıdır.",
            "size, 101, Sayfa boyutu 1 ile 100 arasında olmalıdır.",
            "page, abc, page parametresi geçerli bir tam sayı olmalıdır.",
            "size, abc, size parametresi geçerli bir tam sayı olmalıdır.",
            "page, 1.5, page parametresi geçerli bir tam sayı olmalıdır.",
            "size, 1.5, size parametresi geçerli bir tam sayı olmalıdır.",
            "page, 2147483648, page parametresi geçerli bir tam sayı olmalıdır.",
            "size, 2147483648, size parametresi geçerli bir tam sayı olmalıdır."
    })
    void getTransactionsRejectsInvalidParameters(String name, String value, String message)
            throws Exception {
        mockMvc.perform(get("/api/v1/transactions").param(name, value))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", aMapWithSize(2)))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(message));

        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @CsvSource({
            "100, APPROVED",
            "100.25, APPROVED",
            "99999.99, APPROVED",
            "100000, APPROVED",
            "100000.01, SUSPICIOUS"
    })
    void processTransactionReturnsSavedResult(String amount, String expectedStatus) throws Exception {
        when(repository.save(any(FraudTransaction.class))).thenAnswer(invocation -> {
            FraudTransaction saved = invocation.getArgument(0);
            assertEquals(0, new BigDecimal(amount).compareTo(saved.getAmount()));
            saved.setId(42L);
            return saved;
        });

        mockMvc.perform(post("/api/v1/transactions/process")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"companyId":1,"merchantId":"merchant-1","customerId":"customer-2","amount":%s}
                                """.formatted(amount)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.companyId").value(1))
                .andExpect(jsonPath("$.merchantId").value("merchant-1"))
                .andExpect(jsonPath("$.customerId").value("customer-2"))
                .andExpect(jsonPath("$.amount").value(Double.parseDouble(amount)))
                .andExpect(jsonPath("$.status").value(expectedStatus))
                .andExpect(jsonPath("$.transactionDate").isNotEmpty())
                .andExpect(jsonPath("$.riskScore").value(expectedStatus.equals("SUSPICIOUS") ? 100 : 0))
                .andExpect(jsonPath("$.assessmentVersion").value("rules-v1"))
                .andExpect(jsonPath("$.matchedRules.length()")
                        .value(expectedStatus.equals("SUSPICIOUS") ? 1 : 0));

        verify(repository).save(any(FraudTransaction.class));
        verifyNoMoreInteractions(repository);
    }

    @ParameterizedTest
    @CsvSource({
            "100000.001, İşlem tutarı en fazla 36 tam ve 2 ondalık basamak içermelidir.",
            "0.001, İşlem tutarı en fazla 36 tam ve 2 ondalık basamak içermelidir.",
            "1000000000000000000000000000000000000, İşlem tutarı en fazla 36 tam ve 2 ondalık basamak içermelidir.",
            "0, İşlem tutarı sıfırdan büyük olmalıdır.",
            "-1, İşlem tutarı sıfırdan büyük olmalıdır.",
            "null, İşlem tutarı boş olamaz."
    })
    void processTransactionRejectsInvalidAmount(String amount, String message) throws Exception {
        mockMvc.perform(post("/api/v1/transactions/process")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"companyId":1,"merchantId":"merchant-1","customerId":"customer-2","amount":%s}
                                """.formatted(amount)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Gönderilen işlem bilgileri geçersiz."))
                .andExpect(jsonPath("$.errors.amount").value(message));

        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @CsvSource({
            "merchantId, 256, Firma ID en fazla 255 karakter olabilir.",
            "customerId, 256, Müşteri ID en fazla 255 karakter olabilir.",
            "merchantId, 0, Firma ID boş olamaz.",
            "customerId, 0, Müşteri ID boş olamaz."
    })
    void processTransactionRejectsInvalidIdentifier(String field, int length, String message)
            throws Exception {
        String merchant = field.equals("merchantId") ? "x".repeat(length) : "merchant-1";
        String customer = field.equals("customerId") ? "x".repeat(length) : "customer-2";
        mockMvc.perform(post("/api/v1/transactions/process")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"companyId":1,"merchantId":"%s","customerId":"%s","amount":100}
                                """.formatted(merchant, customer)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors." + field).value(message));

        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"merchantId", "customerId"})
    void processTransactionAcceptsIdentifierAtLengthLimit(String field) throws Exception {
        String merchant = field.equals("merchantId") ? "x".repeat(255) : "merchant-1";
        String customer = field.equals("customerId") ? "x".repeat(255) : "customer-2";
        when(repository.save(any(FraudTransaction.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        mockMvc.perform(post("/api/v1/transactions/process")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"companyId":1,"merchantId":"%s","customerId":"%s","amount":100}
                                """.formatted(merchant, customer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.merchantId").value(merchant))
                .andExpect(jsonPath("$.customerId").value(customer))
                .andExpect(jsonPath("$.status").value("APPROVED"));

        verify(repository).save(any(FraudTransaction.class));
        verifyNoMoreInteractions(repository);
    }

    private FraudTransaction transaction(Long id) {
        FraudTransaction transaction = new FraudTransaction();
        transaction.setId(id);
        Company company = mock(Company.class);
        when(company.getId()).thenReturn(1L);
        transaction.setCompany(company);
        transaction.setMerchantId("merchant-1");
        transaction.setCustomerId("customer-2");
        transaction.setAmount(new BigDecimal("150.25"));
        transaction.setTransactionDate(LocalDateTime.of(2026, 11, 5, 12, 30, 15));
        transaction.setStatus(TransactionStatus.APPROVED);
        return transaction;
    }
    @ParameterizedTest
    @CsvSource({
            "null, Firma kaydı ID boş olamaz.",
            "0, Firma kaydı ID sıfırdan büyük olmalıdır.",
            "-1, Firma kaydı ID sıfırdan büyük olmalıdır."
    })
    void rejectsInvalidCompanyId(String companyId, String message) throws Exception {
        mockMvc.perform(post("/api/v1/transactions/process")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"companyId":%s,"merchantId":"test","customerId":"test","amount":100}
                                """.formatted(companyId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.companyId").value(message));
        verifyNoInteractions(repository);
    }

    @Test
    void rejectsCompanyIdDifferentFromAuthenticatedCompany() throws Exception {
        mockMvc.perform(post("/api/v1/transactions/process")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"companyId":999,"merchantId":"test","customerId":"test","amount":100}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("Bu işlem için yetkiniz yok."));
        verifyNoInteractions(repository);
    }

    private CompanyRepository companyRepositoryWithDemo() {
        CompanyRepository companies = mock(CompanyRepository.class);
        Company company = mock(Company.class);
        when(company.getId()).thenReturn(1L);
        when(companies.findById(1L)).thenReturn(Optional.of(company));
        return companies;
    }
}
