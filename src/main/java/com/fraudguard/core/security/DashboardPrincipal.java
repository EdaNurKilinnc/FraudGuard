package com.fraudguard.core.security;

import com.fraudguard.core.entity.AppUser;
import com.fraudguard.core.entity.UserRole;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import java.util.List;

public class DashboardPrincipal extends User {
    private final Long userId;
    private final Long companyId;
    private final UserRole role;

    public DashboardPrincipal(AppUser user) {
        super(user.getEmail(), user.getPasswordHash(), user.isActive() && user.getCompany().isActive(),
                true, true, true, List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name())));
        userId = user.getId();
        companyId = user.getCompany().getId();
        role = user.getRole();
    }
    public Long userId() { return userId; }
    public Long companyId() { return companyId; }
    public UserRole role() { return role; }
}
