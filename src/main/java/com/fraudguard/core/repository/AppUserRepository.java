package com.fraudguard.core.repository;

import com.fraudguard.core.entity.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.Locale;

@Repository
public interface AppUserRepository extends JpaRepository<AppUser, Long> {

    Optional<AppUser> findByEmail(String email);

    default Optional<AppUser> findByEmailIgnoreCase(String email) {
        if (email == null) {
            return Optional.empty();
        }
        // SQL UPPER/LOWER yerine kayıtla aynı, dil bağımsız dönüşümü kullanır.
        return findByEmail(email.strip().toLowerCase(Locale.ROOT));
    }
}
