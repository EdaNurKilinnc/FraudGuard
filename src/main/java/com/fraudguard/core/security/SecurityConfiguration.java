package com.fraudguard.core.security;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

@Configuration
@EnableWebSecurity
public class SecurityConfiguration {

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    AuthenticationManager apiKeyAuthenticationManager(ApiKeyAuthenticationService service) {
        return authentication -> {
            if (!(authentication instanceof UsernamePasswordAuthenticationToken)
                    || !(authentication.getCredentials() instanceof String rawKey)) {
                throw new BadCredentialsException(ApiKeyAuthenticationService.INVALID_KEY_MESSAGE);
            }
            CompanyPrincipal principal = service.authenticate(rawKey);
            return UsernamePasswordAuthenticationToken.authenticated(principal, null,
                    List.of(new SimpleGrantedAuthority("ROLE_COMPANY")));
        };
    }

    @Bean
    AuthenticationEntryPoint apiKeyAuthenticationEntryPoint() {
        return (request, response, failure) -> {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "ApiKey realm=\"FraudGuard\"");
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED,
                    ApiKeyAuthenticationService.INVALID_KEY_MESSAGE);
        };
    }

    @Bean
    AccessDeniedHandler apiKeyAccessDeniedHandler() {
        return (request, response, failure) -> writeError(response,
                HttpServletResponse.SC_FORBIDDEN, "Bu işlem için yetkiniz yok.");
    }

    @Bean
    SecurityFilterChain apiSecurityFilterChain(HttpSecurity http, AuthenticationManager authenticationManager,
                                               AuthenticationEntryPoint entryPoint,
                                               AccessDeniedHandler accessDeniedHandler) throws Exception {
        // Filtre yalnızca güvenlik zincirine eklenir; ayrıca servlet filtresi olarak kaydedilmez.
        var filter = new ApiKeyAuthenticationFilter(authenticationManager, entryPoint);
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authenticationManager(authenticationManager)
                .exceptionHandling(errors -> errors.authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .authorizeHttpRequests(access -> access
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/api/v1/transactions", "/api/v1/transactions/**").hasRole("COMPANY")
                        .anyRequest().denyAll())
                .addFilterBefore(filter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    private static void writeError(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"status\":" + status + ",\"message\":\"" + message + "\"}");
    }
}
