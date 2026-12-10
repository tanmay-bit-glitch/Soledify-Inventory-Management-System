package com.soledify.auth;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.soledify.audit.AuditEventPublisher;
import com.soledify.audit.SecurityAuditEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

class AuthAndRbacTest {
    private static final String TEST_KEY = "0123456789abcdef0123456789abcdef0123456789abcdef";

    private AuthRepository repository;
    private PasswordEncoder encoder;
    private AuthProperties properties;
    private JwtTokenService tokenService;
    private List<SecurityAuditEvent> events;
    private AuditEventPublisher audit;
    private AuthService authService;
    private RbacAdminService adminService;

    @BeforeEach
    void setUp() {
        repository = mock(AuthRepository.class);
        encoder = new BCryptPasswordEncoder();
        properties = new AuthProperties(
                "soledify-auth",
                TEST_KEY,
                "soledify-warehouse",
                Duration.ofMinutes(15),
                Duration.ofDays(7),
                "soledify_refresh",
                false,
                "Lax",
                "http://127.0.0.1:5173,http://localhost:5173");
        tokenService = new JwtTokenService(properties, repository);
        events = new ArrayList<>();
        audit = events::add;
        authService = new AuthService(repository, encoder, tokenService, properties, audit);
        adminService = new RbacAdminService(repository, encoder, audit);
    }

    @Test
    void rejectsShortSigningKeyOrNonPositiveTtls() {
        assertThrows(IllegalArgumentException.class, () -> new AuthProperties(
                "soledify-auth", "too-short", "soledify-warehouse",
                Duration.ofMinutes(15), Duration.ofDays(7), "c", false, "Lax", "http://127.0.0.1:5173"));
        assertThrows(IllegalArgumentException.class, () -> new AuthProperties(
                "soledify-auth", TEST_KEY, "soledify-warehouse",
                Duration.ZERO, Duration.ofDays(7), "c", false, "Lax", "http://127.0.0.1:5173"));
        assertThrows(IllegalArgumentException.class, () -> new AuthProperties(
                "soledify-auth", TEST_KEY, "soledify-warehouse",
                Duration.ofMinutes(15), Duration.ofSeconds(-1), "c", false, "Lax", "http://127.0.0.1:5173"));
    }

    @Test
    void issues15MinuteJwtAndValidatesOptionATokenVersionImmediately() {
        var user = activeUser(7L, "usr-7", "alice", "SecretPass123!", 3L);
        String jwtValue = tokenService.issueAccessToken(
                user, List.of("INVENTORY_MANAGER"), List.of("inventory.read"), List.of(2L), List.of(9L));
        assertNotNull(jwtValue);

        Jwt validJwt = Jwt.withTokenValue(jwtValue)
                .header("alg", "HS256")
                .issuer("soledify-auth")
                .subject("usr-7")
                .audience(List.of("soledify-warehouse"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(900))
                .claim("uid", 7L)
                .claim("tv", 3L)
                .build();

        when(repository.findTokenState(7L))
                .thenReturn(Optional.of(new AuthRepository.TokenState("usr-7", true, 3L)));
        assertFalse(tokenService.validate(validJwt).hasErrors());

        when(repository.findTokenState(7L))
                .thenReturn(Optional.of(new AuthRepository.TokenState("usr-7", false, 3L)));
        assertTrue(tokenService.validate(validJwt).hasErrors());

        when(repository.findTokenState(7L))
                .thenReturn(Optional.of(new AuthRepository.TokenState("usr-7", true, 4L)));
        assertTrue(tokenService.validate(validJwt).hasErrors());
    }

    @Test
    void loginRejectsBadPasswordUnknownUserAndDisabledUserWithAudit() {
        var req = new MockHttpServletRequest();
        var res = new MockHttpServletResponse();

        when(repository.findUserByIdentifier("missing")).thenReturn(Optional.empty());
        assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(ResponseStatusException.class,
                () -> authService.login(new AuthModels.LoginRequest("missing", "any-pass"), req, res)).getStatusCode());
        assertEquals("LOGIN_FAILED", events.getLast().action());

        var disabled = new AuthRepository.UserRow(
                2L, "usr-2", "bob", "bob@example.org", "Bob", encoder.encode("ValidPass123!"),
                false, 1L, false, 0L, null, Instant.now(), "admin", "admin", Instant.now(), Instant.now());
        when(repository.findUserByIdentifier("bob")).thenReturn(Optional.of(disabled));
        assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(ResponseStatusException.class,
                () -> authService.login(new AuthModels.LoginRequest("bob", "ValidPass123!"), req, res)).getStatusCode());
        assertEquals("LOGIN_FAILED", events.getLast().action());

        var active = activeUser(3L, "usr-3", "carol", "CorrectPass123!", 1L);
        when(repository.findUserByIdentifier("carol")).thenReturn(Optional.of(active));
        assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(ResponseStatusException.class,
                () -> authService.login(new AuthModels.LoginRequest("carol", "WrongPass!"), req, res)).getStatusCode());
        assertEquals("LOGIN_FAILED", events.getLast().action());
    }

    @Test
    void refreshDetectsReuseAndRevokesEntireTokenFamily() {
        String raw = "replayed-raw-token";
        String hash = JwtTokenService.sha256Hex(raw);
        var revokedRow = new AuthRepository.RefreshTokenRow(
                11L, 5L, "fam-xyz", hash, Instant.now().minusSeconds(60),
                Instant.now().plusSeconds(3600), Instant.now().minusSeconds(10), "ROTATED", 12L);
        when(repository.findRefreshTokenForUpdate(hash)).thenReturn(Optional.of(revokedRow));
        when(repository.findUserById(5L, false)).thenReturn(Optional.of(activeUser(5L, "usr-5", "eve", "Pass12345!", 1L)));
        when(repository.revokeFamily("fam-xyz", "REUSE_DETECTED")).thenReturn(1);

        var req = new MockHttpServletRequest();
        req.addHeader(HttpHeaders.ORIGIN, "http://127.0.0.1:5173");
        req.setCookies(new jakarta.servlet.http.Cookie("soledify_refresh", raw));
        var res = new MockHttpServletResponse();

        assertEquals(HttpStatus.UNAUTHORIZED,
                assertThrows(ResponseStatusException.class, () -> authService.refresh(req, res)).getStatusCode());
        verify(repository).revokeFamily("fam-xyz", "REUSE_DETECTED");
        assertEquals("REFRESH_REUSE_DETECTED", events.getLast().action());
        assertTrue(res.getHeader(HttpHeaders.SET_COOKIE).contains("Max-Age=0"));
    }

    @Test
    void refreshEnforcesOriginCsrfProtection() {
        var evilReq = new MockHttpServletRequest();
        evilReq.addHeader(HttpHeaders.ORIGIN, "https://attacker.example");
        var res = new MockHttpServletResponse();
        assertEquals(HttpStatus.FORBIDDEN,
                assertThrows(ResponseStatusException.class, () -> authService.refresh(evilReq, res)).getStatusCode());

        var headerlessReq = new MockHttpServletRequest();
        assertEquals(HttpStatus.FORBIDDEN,
                assertThrows(ResponseStatusException.class, () -> authService.refresh(headerlessReq, res)).getStatusCode());

        var cookieLogoutNoOrigin = new MockHttpServletRequest();
        cookieLogoutNoOrigin.setCookies(new jakarta.servlet.http.Cookie("soledify_refresh", "some-refresh-value"));
        assertEquals(HttpStatus.FORBIDDEN,
                assertThrows(ResponseStatusException.class,
                        () -> authService.logout(null, null, cookieLogoutNoOrigin, res)).getStatusCode());
    }

    @Test
    void adminGuardsPreventSelfDisableLastAdminRemovalAndIncrementTokenVersion() {
        var self = activeUser(1L, "usr-1", "admin", "AdminPass123!", 1L);
        when(repository.findUserById(1L, true)).thenReturn(Optional.of(self));

        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> adminService.disableUser(1L, new AuthModels.VersionRequest(0L), "usr-1")).getStatusCode());

        var other = activeUser(2L, "usr-2", "admin2", "AdminPass123!", 1L);
        when(repository.findUserById(2L, true)).thenReturn(Optional.of(other));
        when(repository.userHasActiveSuperAdmin(2L)).thenReturn(true);
        when(repository.countActiveSuperAdmins()).thenReturn(1L);

        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> adminService.disableUser(2L, new AuthModels.VersionRequest(0L), "usr-1")).getStatusCode());
        InOrder disableOrder = inOrder(repository);
        disableOrder.verify(repository).lockRoleByCode("SUPER_ADMIN");
        disableOrder.verify(repository).findUserById(2L, true);
        disableOrder.verify(repository).countActiveSuperAdmins();

        when(repository.findRolesByIds(List.of(3L))).thenReturn(List.of(
                new AuthModels.RoleSummary(3L, "INVENTORY_MANAGER", "Inventory Manager", null, true, true, 0L, Instant.now())));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> adminService.assignRoles(2L, new AuthModels.AssignRolesRequest(List.of(3L), 0L), "usr-1")).getStatusCode());

        when(repository.countActiveSuperAdmins()).thenReturn(2L);
        when(repository.findUserById(2L, false)).thenReturn(Optional.of(other));
        adminService.assignRoles(2L, new AuthModels.AssignRolesRequest(List.of(3L), 0L), "usr-1");
        verify(repository).incrementTokenVersion(2L);
        assertEquals("USER_ROLES_UPDATED", events.getLast().action());

        when(repository.findRoleDetailById(3L, true)).thenReturn(Optional.of(new AuthModels.RoleDetail(
                3L, "INVENTORY_MANAGER", "Inventory Manager", null, true, true, 0L, Instant.now(), Instant.now(), List.of())));
        when(repository.findRoleDetailById(3L, false)).thenReturn(Optional.of(new AuthModels.RoleDetail(
                3L, "INVENTORY_MANAGER", "Inventory Manager", null, true, true, 1L, Instant.now(), Instant.now(), List.of("inventory.read"))));
        when(repository.findPermissionIdsByCodes(List.of("inventory.read"))).thenReturn(List.of(99L));
        adminService.updateRole(3L, new AuthModels.UpdateRoleRequest(
                "Inventory Manager", "Updated", true, List.of("inventory.read"), 0L), "usr-1");
        verify(repository).incrementTokenVersionForRoleUsers(3L);
        assertEquals("ROLE_PERMISSIONS_UPDATED", events.getLast().action());
    }

    @Test
    void bootstrapIsSafeIdempotentAndRefusesPartialOrElevation() {
        var noop = new InitialAdminBootstrap(repository, encoder, audit, "", "", "", "");
        assertFalse(noop.bootstrap());
        verifyNoInteractions(repository);

        var partial = new InitialAdminBootstrap(repository, encoder, audit, "root", "", "VerySecure123!", "");
        assertThrows(IllegalStateException.class, partial::bootstrap);

        var role = new AuthModels.RoleSummary(1L, "SUPER_ADMIN", "Super Admin", null, true, true, 0L, Instant.now());
        when(repository.findRoleByCode("SUPER_ADMIN")).thenReturn(Optional.of(role));
        when(repository.countAnySuperAdmins()).thenReturn(1L);
        var alreadyExists = new InitialAdminBootstrap(repository, encoder, audit, "admin", "admin@example.org", "VerySecure123!", "Admin");
        assertFalse(alreadyExists.bootstrap());
        verify(repository, never()).insertUser(any(), any(), any(), any(), any(), anyBoolean(), any());

        when(repository.countAnySuperAdmins()).thenReturn(0L);
        when(repository.findUserByIdentifier("existing")).thenReturn(Optional.of(
                activeUser(9L, "usr-9", "existing", "Secret123456!", 1L)));
        var existingUser = new InitialAdminBootstrap(repository, encoder, audit, "existing", "new@example.org", "VerySecure123!", "Admin");
        assertThrows(IllegalStateException.class, existingUser::bootstrap);

        when(repository.findUserByIdentifier("sysadmin")).thenReturn(Optional.empty());
        when(repository.findUserByIdentifier("sysadmin@example.org")).thenReturn(Optional.empty());
        when(repository.insertUser(any(), eq("sysadmin"), eq("sysadmin@example.org"), eq("Sys Admin"), any(), eq(true), eq("bootstrap")))
                .thenReturn(42L);
        var valid = new InitialAdminBootstrap(repository, encoder, audit, "sysadmin", "sysadmin@example.org", "VerySecure123!", "Sys Admin");
        assertTrue(valid.bootstrap());
        verify(repository).replaceUserRoles(42L, List.of(1L), "bootstrap");
        assertEquals("INITIAL_ADMIN_BOOTSTRAPPED", events.getLast().action());
    }

    @Test
    void repeatedLogoutIsIdempotentAndDevTokenCannotChangePassword() {
        var req = new MockHttpServletRequest();
        req.addHeader(HttpHeaders.ORIGIN, "http://127.0.0.1:5173");
        var res = new MockHttpServletResponse();
        assertDoesNotThrow(() -> authService.logout(null, null, req, res));
        assertTrue(res.getHeader(HttpHeaders.SET_COOKIE).contains("Max-Age=0"));

        Jwt devJwt = Jwt.withTokenValue("dev.tok.val")
                .header("alg", "HS256")
                .issuer("soledify-development")
                .subject("dev-warehouse-manager")
                .audience(List.of("soledify-warehouse"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();
        var devAuth = new JwtAuthenticationToken(devJwt, List.of());
        var devProfile = authService.me(devAuth);
        assertEquals("development", devProfile.source());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> authService.changePassword(devAuth, new AuthModels.ChangePasswordRequest("a", "newpassword1"), res)).getStatusCode());
    }

    private AuthRepository.UserRow activeUser(long id, String subject, String username, String password, long tv) {
        return new AuthRepository.UserRow(
                id, subject, username, username + "@example.org", username, encoder.encode(password),
                true, tv, false, 0L, null, null, null, "test", Instant.now(), Instant.now());
    }
}
