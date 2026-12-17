package com.fraudguard.core.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ApiKeyAuthenticationFilterTest {

    private final AuthenticationManager manager = mock(AuthenticationManager.class);
    private final ApiKeyAuthenticationFilter filter = new ApiKeyAuthenticationFilter(manager,
            new SecurityConfiguration().apiKeyAuthenticationEntryPoint());

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void missingKeyReturns401WithoutCallingAuthenticationManagerOrController() throws Exception {
        var response = new MockHttpServletResponse();
        var chain = mock(FilterChain.class);

        filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/transactions"), response, chain);

        assertEquals(401, response.getStatus());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verifyNoInteractions(manager, chain);
    }

    @Test
    void duplicateKeyHeadersAreRejectedBeforeAuthentication() throws Exception {
        var request = requestWithKey();
        request.addHeader(ApiKeyAuthenticationFilter.HEADER_NAME, "second-key");
        var response = new MockHttpServletResponse();
        var chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertEquals(401, response.getStatus());
        verifyNoInteractions(manager, chain);
    }

    @Test
    void rejectedCredentialsReturn401AndStopTheRequest() throws Exception {
        when(manager.authenticate(any(Authentication.class))).thenThrow(new BadCredentialsException("Test failure"));
        var response = new MockHttpServletResponse();
        var chain = mock(FilterChain.class);

        filter.doFilter(requestWithKey(), response, chain);

        assertEquals(401, response.getStatus());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verifyNoInteractions(chain);
    }

    @Test
    void exposesOnlyCompanyPrincipalDuringRequestAndClearsContextAfterwards() throws Exception {
        var authentication = authenticatedCompany();
        when(manager.authenticate(any(Authentication.class))).thenReturn(authentication);
        var called = new AtomicBoolean();

        filter.doFilter(requestWithKey(), new MockHttpServletResponse(), (request, response) -> {
            called.set(true);
            var current = SecurityContextHolder.getContext().getAuthentication();
            assertSame(authentication, current);
            assertEquals(new CompanyPrincipal(42L), current.getPrincipal());
            assertNull(current.getCredentials());
            assertTrue(current.getAuthorities().contains(new SimpleGrantedAuthority("ROLE_COMPANY")));
        });

        assertTrue(called.get());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void clearsContextEvenWhenDownstreamProcessingFails() {
        when(manager.authenticate(any(Authentication.class))).thenReturn(authenticatedCompany());

        assertThrows(ServletException.class, () -> filter.doFilter(requestWithKey(),
                new MockHttpServletResponse(), (request, response) -> {
                    throw new ServletException("Test controller failure");
                }));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    private MockHttpServletRequest requestWithKey() {
        var request = new MockHttpServletRequest("GET", "/api/v1/transactions");
        request.addHeader(ApiKeyAuthenticationFilter.HEADER_NAME, "fg_test-key");
        return request;
    }

    private Authentication authenticatedCompany() {
        return UsernamePasswordAuthenticationToken.authenticated(new CompanyPrincipal(42L), null,
                List.of(new SimpleGrantedAuthority("ROLE_COMPANY")));
    }
}
