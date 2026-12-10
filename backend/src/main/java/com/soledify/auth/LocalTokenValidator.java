package com.soledify.auth;

import java.util.Optional;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Contract used by {@code WarehouseSecurity} to configure and validate locally issued
 * {@code soledify-auth} JWT access tokens without coupling M3 to internal auth repositories.
 */
public interface LocalTokenValidator {
    String issuer();

    Optional<SecretKeySpec> signingKey();

    OAuth2TokenValidatorResult validate(Jwt jwt);
}
