package com.fraudguard.core.repository;

import com.fraudguard.core.entity.CompanyApiKey;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CompanyApiKeyRepository extends JpaRepository<CompanyApiKey, Long> {

    Optional<CompanyApiKey> findByKeyHash(String keyHash);
}
