
package com.fraudguard.core.controller;

// DTO: Dışarıdan gelen işlem verilerini karşılayan sınıfımız.
import com.fraudguard.core.dto.FraudTransactionPageResponse;
import com.fraudguard.core.dto.FraudTransactionRequest;
import com.fraudguard.core.dto.FraudTransactionResponse;
import com.fraudguard.core.service.FraudDetectionService;
import com.fraudguard.core.idempotency.IdempotentTransactionService;
import com.fraudguard.core.security.CompanyPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

// Entity: Veritabanındaki transactions tablosunu temsil eder.
import com.fraudguard.core.entity.FraudTransaction;

// Service: İşlemin şüpheli olup olmadığına karar veren iş mantığı katmanı.

// HTTP yanıtlarını (örneğin 200 OK) oluşturmak için kullanılır.
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.web.server.ResponseStatusException;

// Spring Boot'un REST API anotasyonlarını içerir.
import org.springframework.web.bind.annotation.*;

// DTO üzerindeki doğrulama kurallarını çalıştırır.
import jakarta.validation.Valid;


// @RestController:
// Bu sınıfın HTTP isteklerini karşılayan bir REST Controller
// olduğunu Spring Boot'a bildirir.
@RestController

// @RequestMapping:
// Bu Controller içindeki endpoint'lerin ortak URL yolunu belirler.
@RequestMapping("/api/v1/transactions")

public class FraudTransactionController {

    // Service nesnesi üzerinden sahtekarlık analizini çalıştıracağız.
    // final: Bu referansın constructor ile atanmasını
    // ve sonrasında başka bir nesneye atanamamasını sağlar.
    private final FraudDetectionService service;
    private final IdempotentTransactionService processing;


    // CONSTRUCTOR (YAPICI METOT)
    // Spring Boot, FraudDetectionService nesnesini buraya otomatik verir.
    // Bu yönteme Dependency Injection (Bağımlılık Enjeksiyonu) denir.
    //
    // Böylece Controller, Service nesnesini kendisi oluşturmak zorunda kalmaz.
    public FraudTransactionController(FraudDetectionService service, IdempotentTransactionService processing) {
        this.service = service;
        this.processing = processing;
    }


    @GetMapping
    public ResponseEntity<FraudTransactionPageResponse> getTransactions(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @AuthenticationPrincipal(errorOnInvalidType = true) CompanyPrincipal principal) {
        if (page < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Sayfa numarası sıfır veya daha büyük olmalıdır.");
        }
        if (size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Sayfa boyutu 1 ile 100 arasında olmalıdır.");
        }
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        Page<FraudTransactionResponse> result = service.getTransactions(pageable, principal.companyId())
                .map(FraudTransactionResponse::fromEntity);
        return ResponseEntity.ok(new FraudTransactionPageResponse(
                result.getContent(), result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages()));
    }

    @GetMapping("/{id}")
    public ResponseEntity<FraudTransactionResponse> getTransactionById(
            @PathVariable("id") Long id,
            @AuthenticationPrincipal(errorOnInvalidType = true) CompanyPrincipal principal) {
        FraudTransaction transaction = service.getTransactionById(id, principal.companyId());
        return ResponseEntity.ok(FraudTransactionResponse.fromEntity(transaction));
    }
    // @PostMapping:
    // Dışarıdan gelen HTTP POST isteğini karşılar.
    //
    // Tam adres:
    // http://localhost:8080/api/v1/transactions/process
    @PostMapping("/process")

    // ResponseEntity<FraudTransactionResponse>:
    // İşlem sonucunu HTTP yanıtı olarak döndürmemizi sağlar.
    //
    // @RequestBody:
    // Gelen JSON verisini FraudTransactionRequest nesnesine dönüştürür.
    //
    // @Valid:
    // DTO içerisindeki @NotBlank, @NotNull ve @Positive
    // doğrulama kurallarını çalıştırır.
    //
    // Önceden doğrudan FraudTransaction (Entity) alıyorduk.
    // Artık FraudTransactionRequest (DTO) alıyoruz.
    public ResponseEntity<FraudTransactionResponse> processTransaction(
            @Valid @RequestBody FraudTransactionRequest request,
            @RequestHeader org.springframework.http.HttpHeaders headers,
            @AuthenticationPrincipal(errorOnInvalidType = true) CompanyPrincipal principal) {

        if (!request.getCompanyId().equals(principal.companyId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bu işlem için yetkiniz yok.");
        }
        java.util.List<String> keys = headers.get("Idempotency-Key");
        if (keys != null && keys.size() != 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tek bir Idempotency-Key gönderilmelidir.");
        }


        // 1. ADIM: YENİ ENTITY OLUŞTURMA
        //
        // Kullanıcıdan gelen DTO verilerini veritabanı modeline
        // aktarabilmek için yeni bir FraudTransaction nesnesi oluşturuyoruz.
        FraudTransaction transaction = new FraudTransaction();


        // 2. ADIM: DTO'DAN ENTITY'YE VERİ AKTARMA
        //
        // getMerchantId(): DTO içerisindeki firma bilgisini alır.
        // setMerchantId(): Bu bilgiyi Entity nesnesine yerleştirir.
        transaction.setMerchantId(request.getMerchantId());

        // İşlemi yapan müşterinin bilgisi aktarılır.
        transaction.setCustomerId(request.getCustomerId());

        // İşlem tutarı BigDecimal türünde aktarılır.
        transaction.setAmount(request.getAmount());


        // DİKKAT:
        // id, transactionDate ve status bilgilerini burada atamıyoruz.
        //
        // id: Veritabanı tarafından oluşturulur.
        // transactionDate: Service katmanında belirlenir.
        // status: Fraud Detection kuralları sonucunda belirlenir.
        //
        // Böylece kullanıcı bu alanları doğrudan kontrol edemez.


        // 3. ADIM: SAHTEKARLIK ANALİZİ
        //
        // Hazırladığımız Entity nesnesini Service katmanına gönderiyoruz.
        //
        // Service şu an işlem tutarını kontrol ediyor:
        //
        // 100.000 TL üzerindeyse  -> SUSPICIOUS
        // 100.000 TL veya altıysa -> APPROVED
        //
        // Ardından işlem veritabanına kaydediliyor.
        // Firma kimliği, doğrulanan API anahtarından gelir.
        FraudTransactionResponse result = processing.process(transaction, principal.companyId(),
                keys == null ? null : keys.getFirst());


        // 4. ADIM: HTTP YANITI
        //
        // ResponseEntity.ok():
        // HTTP 200 OK yanıtı döndürür.
        //
        // result:
        // Kaydedilmiş işlemin bilgilerini JSON olarak gönderir.
        //
        // Kaydedilen işlemi ortak Response DTO üzerinden döndürüyoruz.
        return ResponseEntity.ok(result);
    }
}
