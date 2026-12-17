
package com.fraudguard.core.exception;

import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;

// Uygulamadaki Controller'larda oluşan hataları
// merkezi olarak yakalamamızı sağlar.
@RestControllerAdvice
public class GlobalExceptionHandler {

    // DTO doğrulaması başarısız olduğunda çalışır.
    // Örneğin @Positive veya @NotBlank kuralı ihlal edilirse.
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidationErrors(
            MethodArgumentNotValidException ex) {

        // Hatalı alanları ve hata mesajlarını tutacağız.
        Map<String, String> errors = new LinkedHashMap<>();

        // DTO doğrulamasında oluşan alan hatalarını alır.
        ex.getBindingResult().getFieldErrors().forEach(error -> {

            // Örnek: amount -> İşlem tutarı sıfırdan büyük olmalıdır.
            errors.putIfAbsent(
                    error.getField(),
                    error.getDefaultMessage()
            );
        });

        // API'ye döndüreceğimiz hata cevabını oluşturuyoruz.
        Map<String, Object> response = new LinkedHashMap<>();

        response.put("status", 400);
        response.put("message", "Gönderilen işlem bilgileri geçersiz.");
        response.put("errors", errors);

        // HTTP 400 Bad Request yanıtını gönderiyoruz.
        return ResponseEntity.badRequest().body(response);
    }

    @ExceptionHandler({TransactionNotFoundException.class, CompanyNotFoundException.class})
    public ResponseEntity<Map<String, Object>> handleNotFound(
            RuntimeException ex) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("status", 404);
        response.put("message", ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(response);
    }
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, Object>> handleResponseStatus(ResponseStatusException ex) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("status", ex.getStatusCode().value());
        response.put("message", ex.getReason());
        return ResponseEntity.status(ex.getStatusCode()).body(response);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, Object>> handleTypeMismatch(
            MethodArgumentTypeMismatchException ex) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("status", 400);
        response.put("message", ex.getName() + " parametresi geçerli bir tam sayı olmalıdır.");
        return ResponseEntity.badRequest().body(response);
    }
}
