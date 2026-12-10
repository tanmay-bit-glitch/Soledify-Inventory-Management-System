package com.soledify.auth;

import com.soledify.audit.AuditEventPublisher;
import com.soledify.audit.SecurityAuditEvent;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;
import static com.soledify.auth.AuthModels.*;

/**
 * Handles login, refresh-token rotation/reuse detection, logout, password changes, and /api/auth/me.
 */
@Service
class AuthService {
    private static final String DUMMY_BCRYPT = "$2a$10$7EqJtq98hPqEX7fNZaFWoOHi6M1yT4xN8pF6Q1q8eE9T6kW6n6bGa";

    private final AuthRepository repository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenService tokenService;
    private final AuthProperties properties;
    private final AuditEventPublisher audit;

    AuthService(
            AuthRepository repository,
            PasswordEncoder passwordEncoder,
            JwtTokenService tokenService,
            AuthProperties properties,
            AuditEventPublisher audit) {
        this.repository = repository;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.properties = properties;
        this.audit = audit;
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    AuthResponse login(LoginRequest input, HttpServletRequest request, HttpServletResponse response) {
        if (!properties.isLocalSigningConfigured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Local authentication is not configured.");
        }
        String identifier = input.identifier().strip();
        var userOpt = repository.findUserByIdentifier(identifier);
        if (userOpt.isEmpty()) {
            passwordEncoder.matches(input.password(), DUMMY_BCRYPT);
            audit.publish(SecurityAuditEvent.of(
                    "anonymous", "AUTH", "LOGIN_FAILED", "USER", "unknown", "FAILURE",
                    "Unknown username or email.", Map.of("reason", "UNKNOWN_USER")));
            throw invalidCredentials();
        }
        var user = userOpt.get();
        if (!user.active()) {
            passwordEncoder.matches(input.password(), user.passwordHash());
            audit.publish(SecurityAuditEvent.of(
                    user.subject(), "AUTH", "LOGIN_FAILED", "USER", Long.toString(user.id()), "FAILURE",
                    "Account disabled.", Map.of("reason", "USER_DISABLED")));
            throw invalidCredentials();
        }
        if (!passwordEncoder.matches(input.password(), user.passwordHash())) {
            audit.publish(SecurityAuditEvent.of(
                    user.subject(), "AUTH", "LOGIN_FAILED", "USER", Long.toString(user.id()), "FAILURE",
                    "Invalid password.", Map.of("reason", "INVALID_PASSWORD")));
            throw invalidCredentials();
        }

        repository.updateLastLogin(user.id());
        var profile = buildLocalProfile(user);
        String jwt = tokenService.issueAccessToken(
                user, profile.roles(), profile.permissions(), profile.warehouseIds(), profile.projectIds());

        String rawRefresh = tokenService.generateOpaqueRefreshToken();
        Instant issuedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        Instant expiresAt = issuedAt.plus(properties.refreshTokenTtl());
        repository.insertRefreshToken(
                user.id(), UUID.randomUUID().toString(), JwtTokenService.sha256Hex(rawRefresh),
                issuedAt, expiresAt, clientIp(request), request.getHeader(HttpHeaders.USER_AGENT));
        writeRefreshCookie(response, rawRefresh, properties.refreshTokenTtl().toSeconds());

        audit.publish(SecurityAuditEvent.of(
                user.subject(), "AUTH", "LOGIN_SUCCESS", "USER", Long.toString(user.id()), "SUCCESS",
                "User authenticated via local credentials.", Map.of("roles", profile.roles())));

        return new AuthResponse(jwt, "Bearer", properties.accessTokenTtl().toSeconds(), profile);
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    AuthResponse refresh(HttpServletRequest request, HttpServletResponse response) {
        verifyCsrfOriginAndHeader(request, true);
        if (!properties.isLocalSigningConfigured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Local authentication is not configured.");
        }
        String rawRefresh = extractRefreshCookie(request);
        if (!StringUtils.hasText(rawRefresh)) {
            throw invalidRefresh(response, "Missing refresh session.");
        }
        String hash = JwtTokenService.sha256Hex(rawRefresh);
        var tokenRow = repository.findRefreshTokenForUpdate(hash)
                .orElseThrow(() -> invalidRefresh(response, "Invalid refresh session."));

        if (tokenRow.revokedAt() != null) {
            int revokedCount = repository.revokeFamily(tokenRow.familyId(), "REUSE_DETECTED");
            String subject = repository.findUserById(tokenRow.userId(), false)
                    .map(AuthRepository.UserRow::subject)
                    .orElse("uid:" + tokenRow.userId());
            audit.publish(SecurityAuditEvent.of(
                    subject, "AUTH", "REFRESH_REUSE_DETECTED", "REFRESH_FAMILY", tokenRow.familyId(), "FAILURE",
                    "Revoked refresh token was replayed; revoked active family tokens.",
                    Map.of("familyId", tokenRow.familyId(), "revokedCount", revokedCount)));
            throw invalidRefresh(response, "Session is no longer valid.");
        }

        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        if (!tokenRow.expiresAt().isAfter(now)) {
            repository.revokeRefreshToken(tokenRow.id(), "EXPIRED");
            throw invalidRefresh(response, "Refresh session expired.");
        }

        var user = repository.findUserById(tokenRow.userId(), false)
                .orElseThrow(() -> invalidRefresh(response, "User account not found."));
        if (!user.active()) {
            repository.revokeAllUserRefreshTokens(user.id(), "USER_DISABLED");
            audit.publish(SecurityAuditEvent.of(
                    user.subject(), "AUTH", "REFRESH_REJECTED", "USER", Long.toString(user.id()), "FAILURE",
                    "Disabled user attempted token refresh.", Map.of()));
            throw invalidRefresh(response, "User account is disabled.");
        }

        String nextRaw = tokenService.generateOpaqueRefreshToken();
        Instant nextExpires = now.plus(properties.refreshTokenTtl());
        long nextId = repository.insertRefreshToken(
                user.id(), tokenRow.familyId(), JwtTokenService.sha256Hex(nextRaw),
                now, nextExpires, clientIp(request), request.getHeader(HttpHeaders.USER_AGENT));
        repository.markRefreshTokenRotated(tokenRow.id(), nextId);

        var profile = buildLocalProfile(user);
        String jwt = tokenService.issueAccessToken(
                user, profile.roles(), profile.permissions(), profile.warehouseIds(), profile.projectIds());
        writeRefreshCookie(response, nextRaw, properties.refreshTokenTtl().toSeconds());

        return new AuthResponse(jwt, "Bearer", properties.accessTokenTtl().toSeconds(), profile);
    }

    @Transactional
    void logout(LogoutRequest input, JwtAuthenticationToken auth, HttpServletRequest request, HttpServletResponse response) {
        String rawRefresh = extractRefreshCookie(request);
        boolean hasSessionToRevoke = StringUtils.hasText(rawRefresh) || (input != null && input.allSessions());
        verifyCsrfOriginAndHeader(request, hasSessionToRevoke);
        String actor = auth != null ? auth.getName() : null;
        if (StringUtils.hasText(rawRefresh)) {
            String hash = JwtTokenService.sha256Hex(rawRefresh);
            var existing = repository.findRefreshTokenForUpdate(hash);
            if (existing.isPresent() && existing.get().revokedAt() == null) {
                repository.revokeRefreshToken(existing.get().id(), "LOGOUT");
                if (actor == null) {
                    actor = repository.findUserById(existing.get().userId(), false)
                            .map(AuthRepository.UserRow::subject)
                            .orElse("anonymous");
                }
            }
        }
        if (input != null && input.allSessions() && auth != null && isLocalIssuer(auth)) {
            var uidClaim = auth.getToken().getClaims().get("uid");
            if (uidClaim instanceof Number uidNum) {
                long uid = uidNum.longValue();
                repository.revokeAllUserRefreshTokens(uid, "LOGOUT");
                repository.incrementTokenVersion(uid);
                actor = auth.getName();
            }
        }
        clearRefreshCookie(response);
        audit.publish(SecurityAuditEvent.of(
                actor, "AUTH", "LOGOUT", "SESSION", actor == null ? "cookie" : actor, "SUCCESS",
                "Logged out and cleared refresh cookie.", Map.of("allSessions", input != null && input.allSessions())));
    }

    @Transactional(readOnly = true)
    UserProfile me(JwtAuthenticationToken auth) {
        String issuer = Objects.requireNonNullElse(auth.getToken().getClaimAsString("iss"), "");
        if (properties.jwtIssuer().equals(issuer) && auth.getToken().getClaims().get("uid") instanceof Number uidNum) {
            var user = repository.findUserById(uidNum.longValue(), false)
                    .filter(AuthRepository.UserRow::active)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User session is inactive."));
            return buildLocalProfile(user);
        }
        List<String> permissions = auth.getAuthorities().stream().map(a -> a.getAuthority()).sorted().toList();
        List<Long> warehouseIds = numericClaimList(auth, "warehouse_ids");
        List<Long> projectIds = numericClaimList(auth, "project_ids");
        String source = "soledify-development".equals(issuer) ? "development" : "oidc";
        return new UserProfile(
                null,
                auth.getName(),
                auth.getName(),
                null,
                auth.getName(),
                true,
                false,
                List.of(),
                permissions,
                warehouseIds,
                projectIds,
                source);
    }

    @Transactional
    void changePassword(JwtAuthenticationToken auth, ChangePasswordRequest input, HttpServletResponse response) {
        if (!isLocalIssuer(auth) || !(auth.getToken().getClaims().get("uid") instanceof Number uidNum)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Password changes apply only to local accounts.");
        }
        var user = repository.findUserById(uidNum.longValue(), true)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not found."));
        if (!user.active()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User account is disabled.");
        }
        if (!passwordEncoder.matches(input.currentPassword(), user.passwordHash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Current password is incorrect.");
        }
        if (input.currentPassword().equals(input.newPassword())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a new password different from the current password.");
        }
        repository.updatePassword(user.id(), passwordEncoder.encode(input.newPassword()), false);
        repository.revokeAllUserRefreshTokens(user.id(), "PASSWORD_CHANGED");
        clearRefreshCookie(response);
        audit.publish(SecurityAuditEvent.of(
                user.subject(), "AUTH", "PASSWORD_CHANGED", "USER", Long.toString(user.id()), "SUCCESS",
                "User changed password and invalidated existing sessions.", Map.of()));
    }

    private UserProfile buildLocalProfile(AuthRepository.UserRow user) {
        var roles = repository.findUserRoles(user.id(), true).stream().map(RoleSummary::code).toList();
        var permissions = repository.findUserActivePermissionCodes(user.id());
        var warehouseIds = repository.findUserWarehouseScopes(user.id());
        var projectIds = repository.findUserProjectScopes(user.id());
        return new UserProfile(
                user.id(),
                user.subject(),
                user.username(),
                user.email(),
                user.displayName(),
                user.active(),
                user.mustChangePassword(),
                roles,
                permissions,
                warehouseIds,
                projectIds,
                "local");
    }

    private void verifyCsrfOriginAndHeader(HttpServletRequest request, boolean strictOnMissingOrigin) {
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        String referer = request.getHeader(HttpHeaders.REFERER);
        if (StringUtils.hasText(origin)) {
            if (!properties.allowedOrigins().contains(origin.strip())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Request origin is not allowed.");
            }
            return;
        }
        if (StringUtils.hasText(referer)) {
            String refererOrigin = extractOrigin(referer);
            if (refererOrigin == null || !properties.allowedOrigins().contains(refererOrigin)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Request referer origin is not allowed.");
            }
            return;
        }
        if (strictOnMissingOrigin && !StringUtils.hasText(request.getHeader("X-Requested-With"))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Origin or X-Requested-With header is required.");
        }
    }

    private static String extractOrigin(String url) {
        try {
            URI uri = URI.create(url.strip());
            if (uri.getScheme() == null || uri.getHost() == null) {
                return null;
            }
            int port = uri.getPort();
            return port > 0
                    ? uri.getScheme() + "://" + uri.getHost() + ":" + port
                    : uri.getScheme() + "://" + uri.getHost();
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private String extractRefreshCookie(HttpServletRequest request) {
        var cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (var cookie : cookies) {
            if (properties.cookieName().equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    private void writeRefreshCookie(HttpServletResponse response, String value, long maxAgeSeconds) {
        var cookie = ResponseCookie.from(properties.cookieName(), value)
                .httpOnly(true)
                .secure(properties.cookieSecure())
                .sameSite(properties.cookieSameSite())
                .path("/api/auth")
                .maxAge(maxAgeSeconds)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private void clearRefreshCookie(HttpServletResponse response) {
        var cookie = ResponseCookie.from(properties.cookieName(), "")
                .httpOnly(true)
                .secure(properties.cookieSecure())
                .sameSite(properties.cookieSameSite())
                .path("/api/auth")
                .maxAge(0)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private boolean isLocalIssuer(JwtAuthenticationToken auth) {
        return properties.jwtIssuer().equals(auth.getToken().getClaimAsString("iss"));
    }

    private static List<Long> numericClaimList(JwtAuthenticationToken auth, String claim) {
        Object value = auth.getToken().getClaims().get(claim);
        if (!(value instanceof Collection<?> items)) {
            return List.of();
        }
        return items.stream()
                .filter(v -> v instanceof Integer || v instanceof Long)
                .map(v -> ((Number) v).longValue())
                .filter(id -> id > 0)
                .distinct()
                .sorted()
                .toList();
    }

    private static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (StringUtils.hasText(forwarded)) {
            return forwarded.split(",")[0].strip();
        }
        return request.getRemoteAddr();
    }

    private static ResponseStatusException invalidCredentials() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials.");
    }

    private ResponseStatusException invalidRefresh(HttpServletResponse response, String detail) {
        clearRefreshCookie(response);
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, detail);
    }
}
