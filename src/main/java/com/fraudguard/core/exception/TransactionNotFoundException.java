
package com.fraudguard.core.exception;

public class TransactionNotFoundException extends RuntimeException {

    public TransactionNotFoundException(Long id) {
        super("İşlem bulunamadı. ID: " + id);
    }
}
