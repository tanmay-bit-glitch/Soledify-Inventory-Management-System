package com.soledify.warehouse;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.util.StringUtils;

@Configuration
class WarehouseSecurity {
    @Bean
    SecurityFilterChain security(HttpSecurity http, ObjectMapper json) throws Exception {
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> claims(jwt, "permissions").stream()
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .filter(permission -> !permission.isBlank())
                .<GrantedAuthority>map(SimpleGrantedAuthority::new)
                .toList());
        AuthenticationEntryPoint unauthorized = (request, response, error) -> {
            response.setHeader("WWW-Authenticate", "Bearer");
            problem(response, json, HttpStatus.UNAUTHORIZED, "A valid access token is required.");
        };
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(access -> access
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/api/health", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/forecasts").hasAnyAuthority("warehouse.read", "warehouse.manage")
                        .requestMatchers(HttpMethod.GET, "/api/insights", "/api/insights/**")
                            .hasAnyAuthority("warehouse.read", "warehouse.manage", "project.read", "project.manage")
                        .requestMatchers("/api/workspace").hasAnyAuthority("warehouse.read", "warehouse.manage", "project.read", "project.manage")
                        .requestMatchers("/api/projects/*/reservations", "/api/projects/*/reservations/**",
                                "/api/projects/*/allocations", "/api/projects/*/allocations/**",
                                "/api/projects/*/dispatches", "/api/projects/*/dispatches/**",
                                "/api/projects/*/bom/*/recommendations", "/api/projects/*/bom/*/recommendations/**")
                            .hasAnyAuthority("project.read", "project.manage")
                        .requestMatchers(HttpMethod.GET, "/api/projects", "/api/projects/**").hasAnyAuthority("project.read", "project.manage")
                        .requestMatchers("/api/projects", "/api/projects/**").hasAuthority("project.manage")
                        .requestMatchers(HttpMethod.GET, "/api/warehouses", "/api/warehouses/**")
                            .hasAnyAuthority("warehouse.read", "warehouse.manage")
                        .requestMatchers("/api/transfers", "/api/transfers/**")
                            .hasAnyAuthority("warehouse.read", "warehouse.manage")
                        .requestMatchers("/api/warehouses", "/api/warehouses/**").hasAuthority("warehouse.manage")
                        .anyRequest().denyAll())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler((request, response, error) ->
                            problem(response, json, HttpStatus.FORBIDDEN, "You do not have the required permission.")))
                .oauth2ResourceServer(resource -> resource
                        .authenticationEntryPoint(unauthorized)
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(converter)))
                .build();
    }

    @Bean
    JwtDecoder jwtDecoder(
            @Value("${soledify.security.issuer}") String issuer,
            @Value("${soledify.security.audience}") String audience,
            @Value("${soledify.security.development-key:}") String developmentKey,
            Environment environment) {
        NimbusJwtDecoder decoder;
        if (StringUtils.hasText(issuer)) {
            decoder = NimbusJwtDecoder.withIssuerLocation(issuer).build();
        } else if (environment.acceptsProfiles(Profiles.of("dev")) && StringUtils.hasText(developmentKey)) {
            byte[] key = developmentKey.getBytes(StandardCharsets.UTF_8);
            if (key.length < 32) {
                throw new IllegalArgumentException("WAREHOUSE_DEV_SIGNING_KEY must contain at least 32 bytes");
            }
            decoder = NimbusJwtDecoder.withSecretKey(new SecretKeySpec(key, "HmacSHA256")).build();
            issuer = "soledify-development";
        } else {
            return token -> { throw new BadJwtException("Warehouse token validation is not configured"); };
        }

        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer), requiredClaims(audience)));
        return decoder;
    }

    private static OAuth2TokenValidator<Jwt> requiredClaims(String audience) {
        return jwt -> {
            var audiences = claims(jwt, "aud");
            if (audiences.contains(audience) && jwt.getExpiresAt() != null
                    && StringUtils.hasText(jwt.getSubject()) && jwt.getSubject().length() <= 160) {
                return OAuth2TokenValidatorResult.success();
            }
            return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
        };
    }

    static Collection<?> claims(Jwt jwt, String name) {
        Object value = jwt.getClaims().get(name);
        return value instanceof Collection<?> collection ? collection : List.of();
    }

    private static void problem(HttpServletResponse response, ObjectMapper json, HttpStatus status, String detail)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType("application/problem+json");
        json.writeValue(response.getOutputStream(), ProblemDetail.forStatusAndDetail(status, detail));
    }
}
