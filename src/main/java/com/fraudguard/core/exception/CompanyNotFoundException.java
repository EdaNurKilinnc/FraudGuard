package com.fraudguard.core.exception;

public class CompanyNotFoundException extends RuntimeException {

    public CompanyNotFoundException(Long id) {
        super("Firma bulunamadı. ID: " + id);
    }
}
