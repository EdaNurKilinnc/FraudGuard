package com.fraudguard.core.dto;

import com.fraudguard.core.entity.AppUser;
import com.fraudguard.core.entity.UserRole;

public record UserAccountResponse(Long id, Long companyId, String email, UserRole role, boolean active) {
    public static UserAccountResponse from(AppUser user) {
        return new UserAccountResponse(user.getId(), user.getCompany().getId(), user.getEmail(),
                user.getRole(), user.isActive());
    }
}
