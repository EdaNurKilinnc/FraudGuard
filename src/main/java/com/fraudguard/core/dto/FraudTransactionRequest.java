
package com.fraudguard.core.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;
import java.math.BigDecimal;

@Data
public class FraudTransactionRequest {

    @NotNull(message = "Firma kaydı ID boş olamaz.")
    @Positive(message = "Firma kaydı ID sıfırdan büyük olmalıdır.")
    private Long companyId;

    @NotBlank(message = "Firma ID boş olamaz.")
    @Size(max = 255, message = "Firma ID en fazla 255 karakter olabilir.")
    private String merchantId;

    @NotBlank(message = "Müşteri ID boş olamaz.")
    @Size(max = 255, message = "Müşteri ID en fazla 255 karakter olabilir.")
    private String customerId;

    @NotNull(message = "İşlem tutarı boş olamaz.")
    @Positive(message = "İşlem tutarı sıfırdan büyük olmalıdır.")
    @Digits(integer = 36, fraction = 2,
            message = "İşlem tutarı en fazla 36 tam ve 2 ondalık basamak içermelidir.")
    private BigDecimal amount;
}
/**Kendıme not
@NotBlank

Boş, yalnızca boşluklardan oluşan veya
        null metin değerlerini kabul etmez.
 @NotNull

 Değerin null olmamasını sağlar. Ancak tek başına sayının pozitif olup olmadığını kontrol etmez.

 @Positive

 Bir sayının sıfırdan büyük olmasını gerektirir.
 @Data

 Lombok sayesinde getAmount(), setAmount() gibi metotları elle yazmamıza gerek kalmaz.Peki DTO'da neden id, status ve transactionDate yok?
 Çünkü bu bilgileri kullanıcı değil, sistemimiz belirleyecek.ben ctrl kc  yaptım yanlıslıkla commıt seyı acıldı
 **/