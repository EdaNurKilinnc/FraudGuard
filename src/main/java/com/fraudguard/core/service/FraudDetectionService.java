package com.fraudguard.core.service;
//Service (İş Zekası): "Bu işlem sahte mi? Miktarı çok mu yüksek?" gibi kuralları yazacağımız beyin takımımız.
//Süper! Veritabanı tablomuz (Entity) ve veritabanıyla konuşacak kuryemiz (Repository) hazır.
// Şimdi sıra sistemin Beynini, yani karar mekanizmasını yazmaya geldi.
//
//Burada Service katmanını oluşturacağız. İlk sahtekarlık kuralımızı
// çok basit tutalım: Eğer bir işlem 100.000 TL'den büyükse bunu doğrudan
// "ŞÜPHELİ" (SUSPICIOUS) olarak işaretle, değilse "ONAYLANDI" (APPROVED) yap.
import com.fraudguard.core.entity.FraudTransaction;
import com.fraudguard.core.repository.FraudTransactionRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Service
public class FraudDetectionService {

    private final FraudTransactionRepository repository;

    // Kuryemizi (Repository) bu sınıfa dahil ediyoruz (Dependency Injection)
    public FraudDetectionService(FraudTransactionRepository repository) {
        this.repository = repository;
    }

    public FraudTransaction processTransaction(FraudTransaction transaction) {
        // İşlemin yapıldığı anı sisteme kaydedelim
        transaction.setTransactionDate(LocalDateTime.now());

        // Kural 1: İşlem tutarı 100.000'den büyük mü?
        BigDecimal limit = new BigDecimal("100000");

        if (transaction.getAmount().compareTo(limit) > 0) {
            transaction.setStatus("SUSPICIOUS"); // Şüpheli
        } else {
            transaction.setStatus("APPROVED"); // Onaylandı
        }

        // Kararı verdikten sonra veritabanına kaydet
        return repository.save(transaction);
    }
}