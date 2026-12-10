package com.soledify.auth;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

/**
 * Issues local HS256 access JWTs, generates opaque refresh tokens, and validates
 * Option A immediate token-version revocation for {@code soledify-auth} requests.
 */
@Service
class JwtTokenService implements LocalTokenValidator {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final AuthProperties properties;
    private final AuthRepository repository;
    private final JwtEncoder encoder;

    JwtTokenService(AuthProperties properties, AuthRepository repository) {
        this.properties = properties;
        this.repository = repository;
        this.encoder = properties.isLocalSigningConfigured()
                ? new NimbusJwtEncoder(new ImmutableSecret<>(properties.signingKey()))
                : null;
    }

    @Override
    public String issuer() {
        return properties.jwtIssuer();
    }

    @Override
    public Optional<SecretKeySpec> signingKey() {
        return Optional.ofNullable(properties.signingKey());
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        Object uidClaim = jwt.getClaims().get("uid");
        Object tvClaim = jwt.getClaims().get("tv");
        if (!(uidClaim instanceof Number uidNum) || !(tvClaim instanceof Number tvNum)) {
            return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Missing token identity claims.", null));
        }
        long userId = uidNum.longValue();
        long tokenVersion = tvNum.longValue();
        var state = repository.findTokenState(userId);
        if (state.isEmpty() || !state.get().active() || state.get().tokenVersion() != tokenVersion
                || !state.get().subject().equals(jwt.getSubject())) {
            return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Token has been revoked or user is inactive.", null));
        }
        return OAuth2TokenValidatorResult.success();
    }

    String issueAccessToken(
            AuthRepository.UserRow user,
            List<String> roles,
            List<String> permissions,
            List<Long> warehouseIds,
            List<Long> projectIds) {
        if (encoder == null) {
            throw new IllegalStateException("Local authentication signing key (AUTH_JWT_SIGNING_KEY) is not configured.");
        }
        Instant now = Instant.now();
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        var claims = JwtClaimsSet.builder()
                .issuer(properties.jwtIssuer())
                .subject(user.subject())
                .audience(List.of(properties.audience()))
                .issuedAt(now)
                .expiresAt(now.plus(properties.accessTokenTtl()))
                .claim("permissions", permissions)
                .claim("warehouse_ids", warehouseIds)
                .claim("project_ids", projectIds)
                .claim("uid", user.id())
                .claim("tv", user.tokenVersion())
                .claim("roles", roles)
                .build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    String generateOpaqueRefreshToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String sha256Hex(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }
}
