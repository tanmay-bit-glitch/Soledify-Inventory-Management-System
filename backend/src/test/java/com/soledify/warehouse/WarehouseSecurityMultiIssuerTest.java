package com.soledify.warehouse;

import static org.junit.jupiter.api.Assertions.*;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.soledify.auth.LocalTokenValidator;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

class WarehouseSecurityMultiIssuerTest {
    private static final String DEV_KEY = "dev-key-0123456789abcdef0123456789abcdef";
    private static final String AUTH_KEY = "auth-key-0123456789abcdef0123456789abcdef";

    @Test
    void routesLocalAndDevTokensWithIsolatedDbCheckBehavior() throws Exception {
        var security = new WarehouseSecurity();
        var env = new MockEnvironment().withProperty("spring.profiles.active", "dev");
        env.setActiveProfiles("dev");

        AtomicBoolean allowLocal = new AtomicBoolean(true);
        AtomicBoolean localCheckInvoked = new AtomicBoolean(false);
        LocalTokenValidator validator = new LocalTokenValidator() {
            @Override
            public String issuer() {
                return "soledify-auth";
            }

            @Override
            public Optional<SecretKeySpec> signingKey() {
                return Optional.of(new SecretKeySpec(AUTH_KEY.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            }

            @Override
            public OAuth2TokenValidatorResult validate(Jwt jwt) {
                localCheckInvoked.set(true);
                return allowLocal.get()
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
            }
        };
        var beans = new StaticListableBeanFactory();
        beans.addBean("localValidator", validator);

        JwtDecoder decoder = security.jwtDecoder(
                "", "soledify-warehouse", DEV_KEY, env, beans.getBeanProvider(LocalTokenValidator.class));

        String devToken = hs256Token(DEV_KEY, "soledify-development", "dev-manager", List.of("soledify-warehouse"), 600);
        Jwt decodedDev = decoder.decode(devToken);
        assertEquals("dev-manager", decodedDev.getSubject());
        assertFalse(localCheckInvoked.get(), "Development tokens must bypass local DB user checks");

        String localToken = hs256Token(AUTH_KEY, "soledify-auth", "usr-1", List.of("soledify-warehouse"), 600);
        Jwt decodedLocal = decoder.decode(localToken);
        assertEquals("usr-1", decodedLocal.getSubject());
        assertTrue(localCheckInvoked.get());

        allowLocal.set(false);
        assertThrows(JwtException.class, () -> decoder.decode(localToken));

        String expiredLocal = hs256Token(AUTH_KEY, "soledify-auth", "usr-1", List.of("soledify-warehouse"), -120);
        assertThrows(JwtException.class, () -> decoder.decode(expiredLocal));

        String rogue = hs256Token(AUTH_KEY, "rogue-issuer", "usr-1", List.of("soledify-warehouse"), 600);
        assertThrows(JwtException.class, () -> decoder.decode(rogue));
    }

    @Test
    void preservesExternalOidcJwksValidationAlongsideLocalAuth() throws Exception {
        RSAKey rsaKey = new RSAKeyGenerator(2048).keyID("oidc-test-kid").generate();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String issuer = "http://127.0.0.1:" + server.getAddress().getPort();
        String metadata = "{\"issuer\":\"" + issuer + "\",\"jwks_uri\":\"" + issuer + "/jwks\"}";
        String jwks = new JWKSet(rsaKey.toPublicJWK()).toString();

        server.createContext("/.well-known/openid-configuration", exchange -> {
            byte[] bytes = metadata.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.createContext("/jwks", exchange -> {
            byte[] bytes = jwks.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        try {
            var security = new WarehouseSecurity();
            var beans = new StaticListableBeanFactory();
            JwtDecoder decoder = security.jwtDecoder(
                    issuer, "soledify-warehouse", "", new MockEnvironment(),
                    beans.getBeanProvider(LocalTokenValidator.class));

            var claims = new JWTClaimsSet.Builder()
                    .issuer(issuer)
                    .subject("oidc-user-42")
                    .audience(List.of("soledify-warehouse"))
                    .issueTime(new Date())
                    .expirationTime(Date.from(Instant.now().plusSeconds(600)))
                    .claim("permissions", List.of("warehouse.read"))
                    .build();
            var signed = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("oidc-test-kid").build(), claims);
            signed.sign(new RSASSASigner(rsaKey));

            Jwt decoded = decoder.decode(signed.serialize());
            assertEquals("oidc-user-42", decoded.getSubject());
            assertEquals(issuer, decoded.getIssuer().toString());
        } finally {
            server.stop(0);
        }
    }

    private static String hs256Token(String key, String issuer, String subject, List<String> audience, long ttlSeconds)
            throws Exception {
        Instant now = Instant.now();
        var claims = new JWTClaimsSet.Builder()
                .issuer(issuer)
                .subject(subject)
                .audience(audience)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(ttlSeconds)))
                .claim("permissions", List.of("warehouse.read"))
                .claim("uid", 1L)
                .claim("tv", 1L)
                .build();
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(key.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }
}
