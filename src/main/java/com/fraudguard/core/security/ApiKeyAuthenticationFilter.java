package com.fraudguard.core.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

public class ApiKeyAuthenticationFilter extends OncePerRequestFilter {

    public static final String HEADER_NAME = "X-API-Key";

    private final AuthenticationManager authenticationManager;
    private final AuthenticationEntryPoint entryPoint;

    public ApiKeyAuthenticationFilter(AuthenticationManager authenticationManager,
                                      AuthenticationEntryPoint entryPoint) {
        this.authenticationManager = authenticationManager;
        this.entryPoint = entryPoint;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        Authentication authentication;
        try {
            var headers = request.getHeaders(HEADER_NAME);
            if (!headers.hasMoreElements()) {
                throw new BadCredentialsException(ApiKeyAuthenticationService.INVALID_KEY_MESSAGE);
            }
            String rawKey = headers.nextElement();
            if (headers.hasMoreElements()) {
                throw new BadCredentialsException(ApiKeyAuthenticationService.INVALID_KEY_MESSAGE);
            }
            authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated("api-key", rawKey));
        } catch (AuthenticationException failure) {
            SecurityContextHolder.clearContext();
            entryPoint.commence(request, response, failure);
            return;
        }

        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        try {
            chain.doFilter(request, response);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
