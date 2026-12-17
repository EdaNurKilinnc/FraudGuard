package com.fraudguard.core.integration;

import com.fraudguard.core.entity.*;
import com.fraudguard.core.repository.*;
import com.fraudguard.core.service.*;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.http.MediaType;
import jakarta.persistence.EntityManager;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class UserAccountIntegrationTest {
    @Autowired WebApplicationContext context;
    @Autowired AppUserRepository users;
    @Autowired CompanyRepository companies;
    @Autowired PasswordEncoder encoder;
    @Autowired FraudDetectionService transactions;
    @Autowired EntityManager em;
    MockMvc mvc;
    Company company;
    AppUser admin;
    AppUser analyst;
    static final String PASSWORD = "Test-Password-2026!";

    @BeforeEach void setup() {
        company = companies.saveAndFlush(new Company("Oturum Test Firması"));
        String hash = encoder.encode(PASSWORD);
        admin = users.saveAndFlush(new AppUser(company, "admin-session@example.com", hash, UserRole.ADMIN));
        analyst = users.saveAndFlush(new AppUser(company, "analyst-session@example.com", hash, UserRole.ANALYST));
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    MockHttpSession login(String email) throws Exception {
        var tokenResult = mvc.perform(get("/api/v1/auth/csrf")).andExpect(status().isOk()).andReturn();
        MockHttpSession session = (MockHttpSession) tokenResult.getRequest().getSession(false);
        String before = session.getId();
        String token = JsonPath.read(tokenResult.getResponse().getContentAsString(), "$.token");
        var result = mvc.perform(post("/api/v1/auth/login").session(session).header("X-CSRF-TOKEN", token)
                .param("email", email).param("password", PASSWORD))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value(200)).andReturn();
        var authenticated = (MockHttpSession) result.getRequest().getSession(false);
        assertNotEquals(before, authenticated.getId());
        return authenticated;
    }

    @Test void loginAndMeReturnOnlySafeFields() throws Exception {
        mvc.perform(get("/api/v1/auth/me").session(login(" ADMIN-SESSION@EXAMPLE.COM ")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(admin.getId()))
                .andExpect(jsonPath("$.companyId").value(company.getId()))
                .andExpect(jsonPath("$.email").value("admin-session@example.com"))
                .andExpect(jsonPath("$.role").value("ADMIN")).andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.passwordHash").doesNotExist()).andExpect(jsonPath("$.password").doesNotExist());
    }

    @ParameterizedTest @ValueSource(strings = {"/api/v1/auth/me", "/api/v1/users", "/api/v1/dashboard/transactions"})
    void anonymousRequestsAreUnauthorized(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value(401));
    }

    @Test void missingLoginCsrfIsForbidden() throws Exception {
        mvc.perform(post("/api/v1/auth/login").param("email", admin.getEmail()).param("password", PASSWORD))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
    }

    @ParameterizedTest @ValueSource(strings = {"admin-session@example.com", "missing@example.com"})
    void wrongPasswordAndUnknownAccountUseSameResponse(String email) throws Exception {
        mvc.perform(post("/api/v1/auth/login").with(csrf()).param("email", email).param("password", "incorrect"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.message").value("Geçersiz giriş bilgileri."));
    }

    @Test void inactiveAccountCannotLogin() throws Exception {
        admin.deactivate(); users.flush();
        mvc.perform(post("/api/v1/auth/login").with(csrf()).param("email", admin.getEmail()).param("password", PASSWORD))
                .andExpect(status().isUnauthorized());
    }

    @Test void inactiveCompanyCannotLogin() throws Exception {
        em.createNativeQuery("UPDATE companies SET active=false WHERE id=?").setParameter(1, company.getId()).executeUpdate(); em.clear();
        mvc.perform(post("/api/v1/auth/login").with(csrf()).param("email", admin.getEmail()).param("password", PASSWORD))
                .andExpect(status().isUnauthorized());
    }

    @Test void deactivatedAccountCannotContinueUsingExistingSession() throws Exception {
        MockHttpSession session = login(admin.getEmail());
        admin.deactivate(); users.flush();
        mvc.perform(get("/api/v1/auth/me").session(session)).andExpect(status().isUnauthorized());
    }

    @Test void logoutInvalidatesSession() throws Exception {
        var session = login(admin.getEmail());
        mvc.perform(post("/api/v1/auth/logout").session(session).with(csrf())).andExpect(status().isNoContent());
        assertTrue(session.isInvalid());
        mvc.perform(get("/api/v1/auth/me")).andExpect(status().isUnauthorized());
    }

    @Test void logoutRequiresCsrf() throws Exception {
        mvc.perform(post("/api/v1/auth/logout").session(login(admin.getEmail()))).andExpect(status().isForbidden());
    }

    String payload(String email) { return "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\",\"role\":\"ANALYST\",\"companyId\":999999}"; }

    @Test void adminCreatesUserOnlyForOwnCompanyWithEncodedPassword() throws Exception {
        mvc.perform(post("/api/v1/users").session(login(admin.getEmail())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(payload("new@example.com")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.companyId").value(company.getId()))
                .andExpect(jsonPath("$.role").value("ANALYST")).andExpect(jsonPath("$.passwordHash").doesNotExist());
        assertTrue(encoder.matches(PASSWORD, users.findByEmail("new@example.com").orElseThrow().getPasswordHash()));
    }

    @Test void analystCannotCreateUsers() throws Exception {
        long count = users.count();
        mvc.perform(post("/api/v1/users").session(login(analyst.getEmail())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(payload("new@example.com")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
        assertEquals(count, users.count());
    }

    @Test void createRequiresCsrf() throws Exception {
        mvc.perform(post("/api/v1/users").session(login(admin.getEmail()))
                .contentType(MediaType.APPLICATION_JSON).content(payload("new@example.com"))).andExpect(status().isForbidden());
    }

    @Test void duplicateEmailReturnsConflict() throws Exception {
        mvc.perform(post("/api/v1/users").session(login(admin.getEmail())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(payload("ADMIN-SESSION@EXAMPLE.COM")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.status").value(409));
    }

    @ParameterizedTest @ValueSource(strings = {"short", "ğğğğğğğğğğğğğğğğğğğğğğğğğğğğğğğğğğğğğğğğ"})
    void invalidPasswordReturnsBadRequest(String password) throws Exception {
        mvc.perform(post("/api/v1/users").session(login(admin.getEmail())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(payload("new@example.com").replace(PASSWORD, password)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
    }

    @Test void analystReadsOnlyOwnCompanyTransactions() throws Exception {
        Company other = companies.saveAndFlush(new Company("Diğer Oturum Firması"));
        FraudTransaction own = transaction(company.getId());
        FraudTransaction foreign = transaction(other.getId());
        var session = login(analyst.getEmail());
        mvc.perform(get("/api/v1/dashboard/transactions").session(session).param("companyId", other.getId().toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(own.getId()))
                .andExpect(jsonPath("$.content[0].companyId").value(company.getId()));
        mvc.perform(get("/api/v1/dashboard/transactions/{id}", foreign.getId()).session(session))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.status").value(404));
        mvc.perform(get("/api/v1/dashboard/transactions/{id}", own.getId()).session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));
    }

    @Test void dashboardSessionDoesNotReplaceApiKey() throws Exception {
        mvc.perform(get("/api/v1/transactions").session(login(admin.getEmail()))).andExpect(status().isUnauthorized());
    }

    @Test void bootstrapCannotBeUsedAfterAccountsExist() {
        assertThrows(IllegalStateException.class, () -> context.getBean(UserAccountService.class).bootstrap(company.getId(),
                new com.fraudguard.core.dto.UserAccountRequest("owner@example.com", PASSWORD, UserRole.ADMIN)));
    }

    FraudTransaction transaction(Long companyId) {
        var transaction = new FraudTransaction(); transaction.setMerchantId("merchant"); transaction.setCustomerId("customer");
        transaction.setAmount(new java.math.BigDecimal("100"));
        return transactions.processTransaction(transaction, companyId);
    }
}
