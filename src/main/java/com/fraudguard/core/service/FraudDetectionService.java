package com.fraudguard.core.service;

import com.fraudguard.core.audit.TransactionAuditRepository;
import com.fraudguard.core.entity.FraudTransaction;
import com.fraudguard.core.exception.CompanyNotFoundException;
import com.fraudguard.core.repository.CompanyRepository;
import org.springframework.transaction.annotation.Transactional;
import com.fraudguard.core.fraud.FraudAssessmentService;
import com.fraudguard.core.fraud.FraudAssessment;
import com.fraudguard.core.exception.TransactionNotFoundException;
import com.fraudguard.core.repository.FraudTransactionRepository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
public class FraudDetectionService {

    private final FraudTransactionRepository repository;

    private final FraudAssessmentService assessmentService;
    private final CompanyRepository companyRepository;
    private final TransactionAuditRepository audit;

    public FraudDetectionService(FraudTransactionRepository repository,
                                 FraudAssessmentService assessmentService, CompanyRepository companyRepository,
                                 TransactionAuditRepository audit) {
        this.repository = repository;
        this.assessmentService = assessmentService;
        this.companyRepository = companyRepository;
        this.audit = audit;
    }

    // Mevcut fraud analizimiz
    @Transactional
    public FraudTransaction processTransaction(FraudTransaction transaction, Long companyId) {
        validateCompanyId(companyId);
        transaction.setCompany(companyRepository.findById(companyId)
                .orElseThrow(() -> new CompanyNotFoundException(companyId)));

        transaction.setTransactionDate(LocalDateTime.now());

        FraudAssessment assessment = assessmentService.assess(transaction);
        transaction.setStatus(assessment.status());
        transaction.setRiskScore(assessment.riskScore());
        transaction.setAssessmentVersion(assessment.assessmentVersion());
        transaction.setMatchedRules(assessment.matchedRules());

        FraudTransaction saved = repository.save(transaction);
        audit.recordCreated(companyId, saved.getId());
        return saved;
    }

    // Yeni: ID ile işlem sorgulama
    @Transactional(readOnly = true)
    public FraudTransaction getTransactionById(Long id, Long companyId) {
        validateCompanyId(companyId);

        return repository.findByIdAndCompany_Id(id, companyId)
                .orElseThrow(() -> new TransactionNotFoundException(id));
    }

    // Yeni: İşlemleri sayfalayarak listeleme
    @Transactional(readOnly = true)
    public Page<FraudTransaction> getTransactions(Pageable pageable, Long companyId) {
        validateCompanyId(companyId);
        return repository.findAllByCompany_Id(companyId, pageable);
    }

    private void validateCompanyId(Long companyId) {
        if (companyId == null || companyId <= 0) {
            throw new IllegalArgumentException("Firma ID sıfırdan büyük olmalıdır.");
        }
    }
}
