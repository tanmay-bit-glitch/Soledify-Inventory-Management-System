package com.soledify.auth;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Configuration settings for local authentication, JWT issuance, refresh cookies, and CSRF origin checks.
 */
@Component
public class AuthProperties {
    private final String jwtIssuer;
    private final SecretKeySpec signingKey;
    private final String audience;
    private final Duration accessTokenTtl;
    private final Duration refreshTokenTtl;
    private final String cookieName;
    private final boolean cookieSecure;
    private final String cookieSameSite;
    private final List<String> allowedOrigins;

    public AuthProperties(
            @Value("${soledify.auth.jwt-issuer:soledify-auth}") String jwtIssuer,
            @Value("${soledify.auth.jwt-signing-key:}") String jwtSigningKey,
            @Value("${soledify.security.audience:soledify-warehouse}") String audience,
            @Value("${soledify.auth.access-token-ttl:PT15M}") Duration accessTokenTtl,
            @Value("${soledify.auth.refresh-token-ttl:P7D}") Duration refreshTokenTtl,
            @Value("${soledify.auth.cookie-name:soledify_refresh}") String cookieName,
            @Value("${soledify.auth.cookie-secure:false}") boolean cookieSecure,
            @Value("${soledify.auth.cookie-same-site:Lax}") String cookieSameSite,
            @Value("${soledify.auth.allowed-origins:http://127.0.0.1:5173,http://localhost:5173}") String allowedOrigins) {
        if (!StringUtils.hasText(jwtIssuer)) {
            throw new IllegalArgumentException("soledify.auth.jwt-issuer must not be blank");
        }
        if (accessTokenTtl == null || accessTokenTtl.isZero() || accessTokenTtl.isNegative()) {
            throw new IllegalArgumentException("soledify.auth.access-token-ttl must be positive");
        }
        if (refreshTokenTtl == null || refreshTokenTtl.isZero() || refreshTokenTtl.isNegative()) {
            throw new IllegalArgumentException("soledify.auth.refresh-token-ttl must be positive");
        }
        if (StringUtils.hasText(jwtSigningKey)) {
            byte[] keyBytes = jwtSigningKey.getBytes(StandardCharsets.UTF_8);
            if (keyBytes.length < 32) {
                throw new IllegalArgumentException("AUTH_JWT_SIGNING_KEY must contain at least 32 bytes");
            }
            this.signingKey = new SecretKeySpec(keyBytes, "HmacSHA256");
        } else {
            this.signingKey = null;
        }
        this.jwtIssuer = jwtIssuer.strip();
        this.audience = audience.strip();
        this.accessTokenTtl = accessTokenTtl;
        this.refreshTokenTtl = refreshTokenTtl;
        this.cookieName = StringUtils.hasText(cookieName) ? cookieName.strip() : "soledify_refresh";
        this.cookieSecure = cookieSecure;
        this.cookieSameSite = StringUtils.hasText(cookieSameSite) ? cookieSameSite.strip() : "Lax";
        this.allowedOrigins = Arrays.stream(allowedOrigins.split(","))
                .map(String::strip)
                .filter(StringUtils::hasText)
                .toList();
    }

    public String jwtIssuer() {
        return jwtIssuer;
    }

    public boolean isLocalSigningConfigured() {
        return signingKey != null;
    }

    public SecretKeySpec signingKey() {
        return signingKey;
    }

    public String audience() {
        return audience;
    }

    public Duration accessTokenTtl() {
        return accessTokenTtl;
    }

    public Duration refreshTokenTtl() {
        return refreshTokenTtl;
    }

    public String cookieName() {
        return cookieName;
    }

    public boolean cookieSecure() {
        return cookieSecure;
    }

    public String cookieSameSite() {
        return cookieSameSite;
    }

    public List<String> allowedOrigins() {
        return allowedOrigins;
    }
}
