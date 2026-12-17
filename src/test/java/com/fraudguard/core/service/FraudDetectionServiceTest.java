package com.fraudguard.core.service;

import com.fraudguard.core.entity.FraudTransaction;
import com.fraudguard.core.audit.TransactionAuditRepository;
import com.fraudguard.core.entity.Company;
import com.fraudguard.core.exception.CompanyNotFoundException;
import com.fraudguard.core.exception.TransactionNotFoundException;
import com.fraudguard.core.repository.CompanyRepository;
import com.fraudguard.core.entity.TransactionStatus;
import com.fraudguard.core.fraud.FraudRuleEngine;
import com.fraudguard.core.fraud.FraudAssessmentService;
import com.fraudguard.core.fraud.RiskScoringEngine;
import com.fraudguard.core.fraud.DecisionEngine;
import com.fraudguard.core.fraud.HighAmountRule;
import com.fraudguard.core.fraud.FraudRuleResult;
import com.fraudguard.core.fraud.FraudAssessment;
import com.fraudguard.core.repository.FraudTransactionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class FraudDetectionServiceTest {

    @ParameterizedTest
    @CsvSource({
            "99999.99, APPROVED",
            "100000, APPROVED",
            "100000.01, SUSPICIOUS"
    })
    void classifiesAndSavesTransaction(BigDecimal amount, TransactionStatus expectedStatus) {
        FraudTransactionRepository repository = mock(FraudTransactionRepository.class);
        FraudDetectionService service = new FraudDetectionService(
                repository, new FraudAssessmentService(
                        new FraudRuleEngine(List.of(new HighAmountRule())),
                        new RiskScoringEngine(), new DecisionEngine()), companyRepositoryWithDemo(), mock(TransactionAuditRepository.class));
        FraudTransaction transaction = new FraudTransaction();
        transaction.setAmount(amount);

        when(repository.save(same(transaction))).thenAnswer(invocation -> {
            assertEquals(expectedStatus, transaction.getStatus());
            assertNotNull(transaction.getTransactionDate());
            assertEquals(1L, transaction.getCompany().getId());
            assertEquals(expectedStatus == TransactionStatus.SUSPICIOUS ? 100 : 0,
                    transaction.getRiskScore());
            assertEquals("rules-v1", transaction.getAssessmentVersion());
            assertEquals(expectedStatus == TransactionStatus.SUSPICIOUS ? 1 : 0,
                    transaction.getMatchedRules().size());
            return transaction;
        });

        LocalDateTime before = LocalDateTime.now();
        FraudTransaction result = service.processTransaction(transaction, 1L);
        LocalDateTime after = LocalDateTime.now();

        assertSame(transaction, result);
        assertFalse(transaction.getTransactionDate().isBefore(before));
        assertFalse(transaction.getTransactionDate().isAfter(after));
        verify(repository).save(same(transaction));
    }
    @ParameterizedTest
    @CsvSource({
            "10, true, SUSPICIOUS",
            "100001, false, APPROVED"
    })
    void usesEngineResultToDetermineStatus(BigDecimal amount, boolean matched,
                                           TransactionStatus expectedStatus) {
        FraudTransactionRepository repository = mock(FraudTransactionRepository.class);
        FraudRuleEngine engine = mock(FraudRuleEngine.class);
        FraudDetectionService service = new FraudDetectionService(repository,
                new FraudAssessmentService(engine, new RiskScoringEngine(), new DecisionEngine()), companyRepositoryWithDemo(), mock(TransactionAuditRepository.class));
        FraudTransaction transaction = new FraudTransaction();
        transaction.setAmount(amount);
        List<FraudRuleResult> matches = matched
                ? List.of(new FraudRuleResult("TEST_RULE", "Test gerekçesi", 100))
                : List.of();
        when(engine.evaluate(transaction)).thenReturn(matches);
        when(repository.save(same(transaction))).thenReturn(transaction);

        assertSame(transaction, service.processTransaction(transaction, 1L));

        assertEquals(expectedStatus, transaction.getStatus());
        verify(engine).evaluate(transaction);
        verify(repository).save(same(transaction));
    }

    @Test
    void doesNotSaveWhenRuleEvaluationFails() {
        FraudTransactionRepository repository = mock(FraudTransactionRepository.class);
        FraudRuleEngine engine = mock(FraudRuleEngine.class);
        FraudDetectionService service = new FraudDetectionService(repository,
                new FraudAssessmentService(engine, new RiskScoringEngine(), new DecisionEngine()), companyRepositoryWithDemo(), mock(TransactionAuditRepository.class));
        FraudTransaction transaction = new FraudTransaction();
        transaction.setAmount(new BigDecimal("100"));
        IllegalStateException failure = new IllegalStateException("Kural çalıştırılamadı");
        when(engine.evaluate(transaction)).thenThrow(failure);

        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> service.processTransaction(transaction, 1L)));
        verifyNoInteractions(repository);
    }
    @Test
    void missingCompanyStopsEvaluationAndSaving() {
        FraudTransactionRepository transactions = mock(FraudTransactionRepository.class);
        CompanyRepository companies = mock(CompanyRepository.class);
        FraudAssessmentService assessments = mock(FraudAssessmentService.class);
        FraudDetectionService service = new FraudDetectionService(transactions, assessments, companies, mock(TransactionAuditRepository.class));
        when(companies.findById(999L)).thenReturn(Optional.empty());

        assertThrows(CompanyNotFoundException.class,
                () -> service.processTransaction(new FraudTransaction(), 999L));
        verifyNoInteractions(transactions, assessments);
    }

    @Test
    void getsTransactionOnlyThroughTheCompanyScopedQuery() {
        var transactions = mock(FraudTransactionRepository.class);
        var companies = mock(CompanyRepository.class);
        var assessments = mock(FraudAssessmentService.class);
        var service = new FraudDetectionService(transactions, assessments, companies, mock(TransactionAuditRepository.class));
        var transaction = new FraudTransaction();
        when(transactions.findByIdAndCompany_Id(42L, 1L)).thenReturn(Optional.of(transaction));

        assertSame(transaction, service.getTransactionById(42L, 1L));

        verify(transactions).findByIdAndCompany_Id(42L, 1L);
        verifyNoMoreInteractions(transactions);
        verifyNoInteractions(companies, assessments);
    }

    @Test
    void emptyScopedQueryReturnsTheExistingNotFoundError() {
        var transactions = mock(FraudTransactionRepository.class);
        var service = new FraudDetectionService(transactions, mock(FraudAssessmentService.class),
                mock(CompanyRepository.class), mock(TransactionAuditRepository.class));
        when(transactions.findByIdAndCompany_Id(42L, 1L)).thenReturn(Optional.empty());

        var failure = assertThrows(TransactionNotFoundException.class,
                () -> service.getTransactionById(42L, 1L));

        assertEquals("İşlem bulunamadı. ID: 42", failure.getMessage());
        verify(transactions).findByIdAndCompany_Id(42L, 1L);
        verifyNoMoreInteractions(transactions);
    }

    @Test
    void paginationUsesCompanyScopeAndTheRequestedPageable() {
        var transactions = mock(FraudTransactionRepository.class);
        var companies = mock(CompanyRepository.class);
        var assessments = mock(FraudAssessmentService.class);
        var service = new FraudDetectionService(transactions, assessments, companies, mock(TransactionAuditRepository.class));
        var pageable = PageRequest.of(1, 2, Sort.by(Sort.Direction.DESC, "id"));
        var page = new PageImpl<>(List.of(new FraudTransaction()), pageable, 7);
        when(transactions.findAllByCompany_Id(1L, pageable)).thenReturn(page);

        assertSame(page, service.getTransactions(pageable, 1L));

        verify(transactions).findAllByCompany_Id(1L, pageable);
        verifyNoMoreInteractions(transactions);
        verifyNoInteractions(companies, assessments);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(longs = {0, -1})
    void invalidCompanyScopeStopsAllDataAccess(Long companyId) {
        var transactions = mock(FraudTransactionRepository.class);
        var companies = mock(CompanyRepository.class);
        var assessments = mock(FraudAssessmentService.class);
        var service = new FraudDetectionService(transactions, assessments, companies, mock(TransactionAuditRepository.class));

        assertThrows(IllegalArgumentException.class, () -> service.getTransactionById(42L, companyId));
        assertThrows(IllegalArgumentException.class,
                () -> service.getTransactions(PageRequest.of(0, 10), companyId));
        assertThrows(IllegalArgumentException.class,
                () -> service.processTransaction(new FraudTransaction(), companyId));
        verifyNoInteractions(transactions, companies, assessments);
    }

    @Test
    void processingUsesTrustedCompanyInsteadOfAnEntityCompanyHint() {
        var transactions = mock(FraudTransactionRepository.class);
        var companies = mock(CompanyRepository.class);
        var assessments = mock(FraudAssessmentService.class);
        var service = new FraudDetectionService(transactions, assessments, companies, mock(TransactionAuditRepository.class));
        Company trusted = mock(Company.class);
        FraudTransaction transaction = new FraudTransaction();
        transaction.setCompany(mock(Company.class));
        when(companies.findById(1L)).thenReturn(Optional.of(trusted));
        when(assessments.assess(transaction)).thenReturn(
                new FraudAssessment(0, TransactionStatus.APPROVED, "rules-v1", List.of()));
        when(transactions.save(transaction)).thenReturn(transaction);

        assertSame(transaction, service.processTransaction(transaction, 1L));

        assertSame(trusted, transaction.getCompany());
        verify(transactions).save(transaction);
    }

    @Test
    void auditUsesPersistedIdAndTrustedCompanyAfterSaving() {
        var transactions = mock(FraudTransactionRepository.class);
        var audit = mock(TransactionAuditRepository.class);
        var assessments = mock(FraudAssessmentService.class);
        var service = new FraudDetectionService(transactions, assessments, companyRepositoryWithDemo(), audit);
        var input = new FraudTransaction();
        var saved = new FraudTransaction();
        saved.setId(42L);
        when(assessments.assess(input)).thenReturn(
                new FraudAssessment(0, TransactionStatus.APPROVED, "rules-v1", List.of()));
        when(transactions.save(input)).thenReturn(saved);

        assertSame(saved, service.processTransaction(input, 1L));

        var order = org.mockito.Mockito.inOrder(transactions, audit);
        order.verify(transactions).save(input);
        order.verify(audit).recordCreated(1L, 42L);
        verifyNoMoreInteractions(audit);
    }

    @Test
    void failedTransactionSaveDoesNotWriteAudit() {
        var transactions = mock(FraudTransactionRepository.class);
        var audit = mock(TransactionAuditRepository.class);
        var assessments = mock(FraudAssessmentService.class);
        var service = new FraudDetectionService(transactions, assessments, companyRepositoryWithDemo(), audit);
        var input = new FraudTransaction();
        when(assessments.assess(input)).thenReturn(
                new FraudAssessment(0, TransactionStatus.APPROVED, "rules-v1", List.of()));
        var failure = new IllegalStateException("Save failed");
        when(transactions.save(input)).thenThrow(failure);

        assertSame(failure, assertThrows(IllegalStateException.class, () -> service.processTransaction(input, 1L)));
        verifyNoInteractions(audit);
    }

    @Test
    void auditFailureIsPropagatedRatherThanSilentlyIgnored() {
        var transactions = mock(FraudTransactionRepository.class);
        var audit = mock(TransactionAuditRepository.class);
        var assessments = mock(FraudAssessmentService.class);
        var service = new FraudDetectionService(transactions, assessments, companyRepositoryWithDemo(), audit);
        var input = new FraudTransaction();
        input.setId(42L);
        when(assessments.assess(input)).thenReturn(
                new FraudAssessment(0, TransactionStatus.APPROVED, "rules-v1", List.of()));
        when(transactions.save(input)).thenReturn(input);
        var failure = new IllegalStateException("Audit failed");
        org.mockito.Mockito.doThrow(failure).when(audit).recordCreated(1L, 42L);

        assertSame(failure, assertThrows(IllegalStateException.class, () -> service.processTransaction(input, 1L)));
    }

    private CompanyRepository companyRepositoryWithDemo() {
        CompanyRepository companies = mock(CompanyRepository.class);
        Company company = mock(Company.class);
        when(company.getId()).thenReturn(1L);
        when(companies.findById(1L)).thenReturn(Optional.of(company));
        return companies;
    }
}
