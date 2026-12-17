package com.fraudguard.core.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

@Entity
@Table(name = "company_api_keys")
public class CompanyApiKey {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotNull(message = "API anahtarı bir firmaya bağlı olmalıdır.")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "company_id", nullable = false)
    private Company company;

    @NotNull(message = "API anahtarı özeti boş olamaz.")
    @Pattern(regexp = "[0-9a-f]{64}", message = "API anahtarı özeti geçerli bir SHA-256 özeti olmalıdır.")
    @Column(name = "key_hash", nullable = false, unique = true, length = 64)
    private String keyHash;

    @Column(nullable = false)
    private boolean active = true;

    protected CompanyApiKey() {
    }

    public CompanyApiKey(Company company, String keyHash) {
        this.company = company;
        this.keyHash = keyHash;
    }

    public Long getId() {
        return id;
    }

    public Company getCompany() {
        return company;
    }

    public String getKeyHash() {
        return keyHash;
    }

    public boolean isActive() {
        return active;
    }

    public void revoke() {
        active = false;
    }
}
