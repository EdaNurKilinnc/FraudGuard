package com.fraudguard.core.controller;

import com.fraudguard.core.entity.FraudTransaction;
import com.fraudguard.core.entity.TransactionStatus;
import com.fraudguard.core.exception.GlobalExceptionHandler;
import com.fraudguard.core.repository.FraudTransactionRepository;
import com.fraudguard.core.service.FraudDetectionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class FraudTransactionControllerTest {

    private FraudTransactionRepository repository;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        repository = mock(FraudTransactionRepository.class);
        FraudDetectionService service = new FraudDetectionService(repository);
        mockMvc = MockMvcBuilders.standaloneSetup(new FraudTransactionController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void getTransactionByIdReturnsResponseDtoWhenFound() throws Exception {
        FraudTransaction transaction = new FraudTransaction();
        transaction.setId(42L);
        transaction.setMerchantId("merchant-1");
        transaction.setCustomerId("customer-2");
        transaction.setAmount(new BigDecimal("125000.50"));
        transaction.setTransactionDate(LocalDateTime.of(2026, 11, 5, 12, 30, 15));
        transaction.setStatus(TransactionStatus.SUSPICIOUS);
        when(repository.findById(42L)).thenReturn(Optional.of(transaction));

        mockMvc.perform(get("/api/v1/transactions/{id}", 42L))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", aMapWithSize(6)))
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.merchantId").value("merchant-1"))
                .andExpect(jsonPath("$.customerId").value("customer-2"))
                .andExpect(jsonPath("$.amount").value(125000.50))
                .andExpect(jsonPath("$.transactionDate").value("2026-11-05T12:30:15"))
                .andExpect(jsonPath("$.status").value("SUSPICIOUS"));

        verify(repository).findById(42L);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void getTransactionByIdReturns404WhenNotFound() throws Exception {
        when(repository.findById(999L)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/transactions/{id}", 999L))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", aMapWithSize(2)))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("İşlem bulunamadı. ID: 999"));

        verify(repository).findById(999L);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void getTransactionsReturnsDtoContentAndPageMetadata() throws Exception {
        PageRequest pageable = PageRequest.of(1, 2, Sort.by(Sort.Direction.DESC, "id"));
        FraudTransaction newer = transaction(8L);
        FraudTransaction older = transaction(7L);
        when(repository.findAll(pageable))
                .thenReturn(new PageImpl<>(List.of(newer, older), pageable, 9));

        mockMvc.perform(get("/api/v1/transactions").param("page", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", aMapWithSize(5)))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0]", aMapWithSize(6)))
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

        verify(repository).findAll(pageable);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void getTransactionsUsesDefaultPageSizeAndDescendingIdSort() throws Exception {
        PageRequest pageable = PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "id"));
        when(repository.findAll(pageable))
                .thenReturn(new PageImpl<>(List.of(transaction(2L), transaction(1L)), pageable, 2));

        mockMvc.perform(get("/api/v1/transactions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(2))
                .andExpect(jsonPath("$.content[1].id").value(1))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(1));

        verify(repository).findAll(pageable);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void getTransactionsReturnsEmptyPage() throws Exception {
        PageRequest pageable = PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "id"));
        when(repository.findAll(pageable)).thenReturn(Page.empty(pageable));

        mockMvc.perform(get("/api/v1/transactions").param("page", "0").param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", aMapWithSize(5)))
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));

        verify(repository).findAll(pageable);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void getTransactionsAcceptsMaximumSize() throws Exception {
        PageRequest pageable = PageRequest.of(0, 100, Sort.by(Sort.Direction.DESC, "id"));
        when(repository.findAll(pageable)).thenReturn(Page.empty(pageable));

        mockMvc.perform(get("/api/v1/transactions").param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(100));

        verify(repository).findAll(pageable);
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

    private FraudTransaction transaction(Long id) {
        FraudTransaction transaction = new FraudTransaction();
        transaction.setId(id);
        transaction.setMerchantId("merchant-1");
        transaction.setCustomerId("customer-2");
        transaction.setAmount(new BigDecimal("150.25"));
        transaction.setTransactionDate(LocalDateTime.of(2026, 11, 5, 12, 30, 15));
        transaction.setStatus(TransactionStatus.APPROVED);
        return transaction;
    }
}
