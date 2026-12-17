package com.fraudguard.core.security;

import com.fraudguard.core.dto.UserAccountRequest;
import com.fraudguard.core.entity.UserRole;
import com.fraudguard.core.service.UserAccountService;
import jakarta.validation.Validator;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;

@Configuration
public class AdminBootstrapConfiguration {
    @Bean
    @ConditionalOnProperty(name = "fraudguard.bootstrap-admin", havingValue = "true")
    ApplicationRunner bootstrapAdmin(UserAccountService service, Validator validator) {
        return args -> {
            var request = new UserAccountRequest(System.getenv("FRAUDGUARD_BOOTSTRAP_EMAIL"),
                    System.getenv("FRAUDGUARD_BOOTSTRAP_PASSWORD"), UserRole.ADMIN);
            if (!validator.validate(request).isEmpty()) throw new IllegalArgumentException("Geçerli ilk yönetici bilgileri gerekli.");
            service.bootstrap(Long.valueOf(System.getenv("FRAUDGUARD_BOOTSTRAP_COMPANY_ID")), request);
        };
    }
}
