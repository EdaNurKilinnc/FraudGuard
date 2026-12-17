package com.fraudguard.core.repository;
//Repository (Veri Deposu): Veritabanına gidip gelen, kayıt yapan kuryemiz.
import com.fraudguard.core.entity.FraudTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface FraudTransactionRepository extends JpaRepository<FraudTransaction, Long> {

    Optional<FraudTransaction> findByIdAndCompany_Id(Long id, Long companyId);

    Page<FraudTransaction> findAllByCompany_Id(Long companyId, Pageable pageable);
}
