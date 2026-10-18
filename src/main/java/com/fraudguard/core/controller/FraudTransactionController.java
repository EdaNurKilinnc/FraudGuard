package com.fraudguard.core.controller;
//Şu an elimizde veritabanı (Entity), kurye (Repository) ve beyin (Service) var.
// Ancak dışarıdaki bir firmanın (B2B) veya müşterinin bize veri gönderebilmesi için
// bir API Kapısı (Controller) inşa etmemiz gerekiyor.
import com.fraudguard.core.entity.FraudTransaction;
import com.fraudguard.core.service.FraudDetectionService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/transactions")
public class FraudTransactionController {

    private final FraudDetectionService service;

    // Servisimizi (Beynimizi) bu kapıya bağlıyoruz
    public FraudTransactionController(FraudDetectionService service) {
        this.service = service;
    }

    // Dışarıdan POST isteğiyle (JSON formatında) gelen veriyi karşılıyoruz
    @PostMapping("/process")
    public ResponseEntity<FraudTransaction> processTransaction(@Valid @RequestBody FraudTransaction transaction) {

        // Gelen işlemi servisimize gönderip sahtekarlık kontrolünden geçiriyoruz
        FraudTransaction result = service.processTransaction(transaction);

        // Çıkan sonucu (ŞÜPHELİ veya ONAYLANDI) karşı tarafa geri gönderiyoruz
        return ResponseEntity.ok(result);
    }
}
//Bu kod ne anlama geliyor?
       // Uygulamamız çalıştığında, http://localhost:8080/api/v1/transactions/process
// adresi bizim resmi giriş kapımız olacak. Bir firma bu adrese işlem bilgilerini gönderdiğinde,
// bu kod o bilgileri alıp az önce yazdığımız sahtekarlık tespit servisine teslim edecek.