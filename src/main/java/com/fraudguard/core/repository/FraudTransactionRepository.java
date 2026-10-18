package com.fraudguard.core.repository;
//Repository (Veri Deposu): Veritabanına gidip gelen, kayıt yapan kuryemiz.
import com.fraudguard.core.entity.FraudTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface FraudTransactionRepository extends JpaRepository<FraudTransaction, Long> {
}