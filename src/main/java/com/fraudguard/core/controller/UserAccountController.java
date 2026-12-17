package com.fraudguard.core.controller;

import com.fraudguard.core.dto.*;
import com.fraudguard.core.security.DashboardPrincipal;
import com.fraudguard.core.service.*;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.*;
import org.springframework.data.domain.*;

@RestController
@RequestMapping("/api/v1")
public class UserAccountController {
    private final UserAccountService users;
    private final FraudDetectionService transactions;
    public UserAccountController(UserAccountService users, FraudDetectionService transactions) {
        this.users = users; this.transactions = transactions;
    }

    public record CsrfResponse(String headerName, String parameterName, String token) {}
    @GetMapping("/auth/csrf")
    public CsrfResponse csrf(CsrfToken token) {
        return new CsrfResponse(token.getHeaderName(), token.getParameterName(), token.getToken());
    }
    @GetMapping("/auth/me")
    public UserAccountResponse me(@AuthenticationPrincipal DashboardPrincipal principal) { return users.current(principal); }

    @PostMapping("/users")
    public ResponseEntity<UserAccountResponse> create(@AuthenticationPrincipal DashboardPrincipal principal,
                                                     @Valid @RequestBody UserAccountRequest request) {
        return ResponseEntity.status(201).body(users.create(principal, request));
    }

    @GetMapping("/dashboard/transactions/{id}")
    public FraudTransactionResponse byId(@AuthenticationPrincipal DashboardPrincipal principal, @PathVariable Long id) {
        users.current(principal);
        return FraudTransactionResponse.fromEntity(transactions.getTransactionById(id, principal.companyId()));
    }

    @GetMapping("/dashboard/transactions")
    public FraudTransactionPageResponse page(@AuthenticationPrincipal DashboardPrincipal principal,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size) {
        users.current(principal);
        if (page < 0 || size < 1 || size > 100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Geçersiz sayfalama parametreleri.");
        var result = transactions.getTransactions(PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id")),
                principal.companyId()).map(FraudTransactionResponse::fromEntity);
        return new FraudTransactionPageResponse(result.getContent(), result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages());
    }
}
