package com.fraudguard.core.dto;

import com.fraudguard.core.entity.UserRole;
import jakarta.validation.constraints.*;
import java.nio.charset.StandardCharsets;

public record UserAccountRequest(
        @NotBlank @Email @Size(max = 255) String email,
        @NotNull @Size(min = 12, max = 72) String password,
        @NotNull UserRole role) {
    @AssertTrue(message = "Parola UTF-8 olarak en fazla 72 bayt olabilir.")
    public boolean isPasswordWithinByteLimit() {
        return password == null || password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }
}
