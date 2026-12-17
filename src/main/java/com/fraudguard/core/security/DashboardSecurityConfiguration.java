package com.fraudguard.core.security;

import com.fraudguard.core.service.UserAccountService;
import org.springframework.context.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class DashboardSecurityConfiguration {
    @Bean
    @Order(1)
    SecurityFilterChain dashboardChain(HttpSecurity http, UserAccountService users, PasswordEncoder encoder) throws Exception {
        var provider = new DaoAuthenticationProvider(users);
        provider.setPasswordEncoder(encoder);
        return http.securityMatcher("/api/v1/auth/**", "/api/v1/users/**", "/api/v1/dashboard/**")
                .authenticationManager(new ProviderManager(provider))
                .httpBasic(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(access -> access
                        .requestMatchers("/api/v1/auth/csrf", "/api/v1/auth/login").permitAll()
                        .requestMatchers("/api/v1/users", "/api/v1/users/**").hasRole("ADMIN")
                        .anyRequest().hasAnyRole("ADMIN", "ANALYST"))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((req, res, ex) -> error(res, 401, "Giriş yapmalısınız."))
                        .accessDeniedHandler((req, res, ex) -> error(res, 403, "Bu işlem için yetkiniz yok.")))
                .formLogin(form -> form.loginProcessingUrl("/api/v1/auth/login").usernameParameter("email")
                        .successHandler((req, res, auth) -> error(res, 200, "Giriş başarılı."))
                        .failureHandler((req, res, ex) -> error(res, 401, "Geçersiz giriş bilgileri.")))
                .logout(logout -> logout.logoutUrl("/api/v1/auth/logout").invalidateHttpSession(true)
                        .deleteCookies("JSESSIONID").logoutSuccessHandler((req, res, auth) -> res.setStatus(204)))
                .build();
    }

    private static void error(jakarta.servlet.http.HttpServletResponse response, int status, String message)
            throws java.io.IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"status\":" + status + ",\"message\":\"" + message + "\"}");
    }
}
