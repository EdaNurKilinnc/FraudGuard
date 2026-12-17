package com.fraudguard.core.service;

import com.fraudguard.core.dto.*;
import com.fraudguard.core.entity.*;
import com.fraudguard.core.repository.*;
import com.fraudguard.core.security.DashboardPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.dao.DataIntegrityViolationException;

@Service
public class UserAccountService implements UserDetailsService {
    private final AppUserRepository users;
    private final CompanyRepository companies;
    private final PasswordEncoder encoder;

    public UserAccountService(AppUserRepository users, CompanyRepository companies, PasswordEncoder encoder) {
        this.users = users; this.companies = companies; this.encoder = encoder;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String email) {
        return new DashboardPrincipal(users.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new UsernameNotFoundException("Geçersiz giriş bilgileri.")));
    }

    @Transactional(readOnly = true)
    public UserAccountResponse current(DashboardPrincipal principal) {
        return UserAccountResponse.from(requireCurrent(principal));
    }

    private AppUser requireCurrent(DashboardPrincipal principal) {
        AppUser user = users.findById(principal.userId()).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Oturum geçersiz."));
        if (!user.isActive() || !user.getCompany().isActive()
                || !user.getCompany().getId().equals(principal.companyId()) || user.getRole() != principal.role()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Oturum geçersiz.");
        }
        return user;
    }

    @Transactional
    public UserAccountResponse create(DashboardPrincipal principal, UserAccountRequest request) {
        AppUser admin = requireCurrent(principal);
        if (admin.getRole() != UserRole.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bu işlem için yetkiniz yok.");
        }
        return persist(admin.getCompany(), request);
    }

    private UserAccountResponse persist(Company company, UserAccountRequest request) {
        try {
            return UserAccountResponse.from(users.saveAndFlush(new AppUser(company, request.email(),
                    encoder.encode(request.password()), request.role())));
        } catch (DataIntegrityViolationException failure) {
            if (failure.getMostSpecificCause() instanceof java.sql.SQLException sql && "23505".equals(sql.getSQLState())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Kullanıcı oluşturulamadı.");
            }
            throw failure;
        }
    }

    @Transactional
    public UserAccountResponse bootstrap(Long companyId, UserAccountRequest request) {
        if (users.count() != 0) throw new IllegalStateException("İlk yönetici zaten oluşturulmuş.");
        Company company = companies.findById(companyId).filter(Company::isActive).orElseThrow();
        if (request.role() != UserRole.ADMIN) throw new IllegalArgumentException("İlk kullanıcı ADMIN olmalıdır.");
        return persist(company, request);
    }
}
