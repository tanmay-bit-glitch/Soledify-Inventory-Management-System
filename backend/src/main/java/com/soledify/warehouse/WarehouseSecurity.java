package com.soledify.warehouse;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jwt.SignedJWT;
import com.soledify.auth.LocalTokenValidator;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.util.Collection;
import java.util.List;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.ObjectProvider;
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
                        .requestMatchers(HttpMethod.POST, "/api/auth/login", "/api/auth/refresh", "/api/auth/logout").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/me").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/auth/change-password").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/users/directory")
                            .hasAnyAuthority("users.read", "users.manage", "warehouse.manage", "project.manage")
                        .requestMatchers(HttpMethod.GET, "/api/users", "/api/users/**")
                            .hasAnyAuthority("users.read", "users.manage")
                        .requestMatchers("/api/users", "/api/users/**").hasAuthority("users.manage")
                        .requestMatchers(HttpMethod.GET, "/api/roles", "/api/roles/**")
                            .hasAnyAuthority("users.read", "users.manage", "roles.manage")
                        .requestMatchers("/api/roles", "/api/roles/**").hasAuthority("roles.manage")
                        .requestMatchers(HttpMethod.GET, "/api/permissions")
                            .hasAnyAuthority("users.read", "users.manage", "roles.manage")
                        .requestMatchers(HttpMethod.GET, "/api/forecasts").hasAnyAuthority("warehouse.read", "warehouse.manage")
                        .requestMatchers(HttpMethod.GET, "/api/insights", "/api/insights/**")
                            .hasAnyAuthority("warehouse.read", "warehouse.manage", "project.read", "project.manage")
                        .requestMatchers(HttpMethod.GET, "/api/catalog", "/api/catalog/**")
                            .hasAnyAuthority("catalog.read", "catalog.manage")
                        .requestMatchers("/api/catalog", "/api/catalog/**")
                            .hasAuthority("catalog.manage")
                        .requestMatchers(HttpMethod.GET, "/api/inventory/adjustments")
                            .hasAnyAuthority("inventory.adjust", "inventory.adjust.approve")
                        .requestMatchers(HttpMethod.POST, "/api/inventory/adjustments").hasAuthority("inventory.adjust")
                        .requestMatchers(HttpMethod.POST, "/api/inventory/adjustments/*/approve",
                                "/api/inventory/adjustments/*/reject").hasAuthority("inventory.adjust.approve")
                        .requestMatchers(HttpMethod.GET, "/api/inventory", "/api/inventory/**")
                            .hasAuthority("inventory.read")
                        .requestMatchers("/api/workspace")
                            .hasAnyAuthority(
                                    "warehouse.read", "warehouse.manage", "warehouse.create",
                                    "project.read", "project.manage", "project.create",
                                    "catalog.read", "catalog.manage", "inventory.read",
                                    "users.read", "users.manage", "roles.manage",
                                    "supplier.read", "supplier.manage",
                                    "purchase_order.read", "purchase_order.manage", "purchase_order.approve",
                                    "grn.read", "grn.manage",
                                    "customer.read", "customer.manage",
                                    "quotation.read", "quotation.manage",
                                    "sales_order.read", "sales_order.manage",
                                    "analytics.read", "analytics.manage",
                                    "audit.read",
                                    "portal.supplier", "portal.customer")
                        .requestMatchers("/api/projects/*/reservations", "/api/projects/*/reservations/**",
                                "/api/projects/*/allocations", "/api/projects/*/allocations/**",
                                "/api/projects/*/dispatches", "/api/projects/*/dispatches/**",
                                "/api/projects/*/bom/*/recommendations", "/api/projects/*/bom/*/recommendations/**")
                            .hasAnyAuthority("project.read", "project.manage")
                        .requestMatchers(HttpMethod.GET, "/api/projects", "/api/projects/**").hasAnyAuthority("project.read", "project.manage")
                        .requestMatchers(HttpMethod.POST, "/api/projects").hasAuthority("project.create")
                        .requestMatchers("/api/projects", "/api/projects/**").hasAuthority("project.manage")
                        .requestMatchers(HttpMethod.GET, "/api/warehouses", "/api/warehouses/**")
                            .hasAnyAuthority("warehouse.read", "warehouse.manage")
                        .requestMatchers(HttpMethod.POST, "/api/warehouses").hasAuthority("warehouse.create")
                        .requestMatchers("/api/transfers", "/api/transfers/**")
                            .hasAnyAuthority("warehouse.read", "warehouse.manage")
                        // Member 2 Procurement, Commercial, Analytics & Portal endpoints
                        .requestMatchers(HttpMethod.GET, "/api/suppliers", "/api/suppliers/**")
                            .hasAnyAuthority("supplier.read", "supplier.manage", "purchase_order.manage")
                        .requestMatchers("/api/suppliers", "/api/suppliers/**").hasAuthority("supplier.manage")
                        .requestMatchers(HttpMethod.GET, "/api/purchase-orders/variants")
                            .hasAnyAuthority("purchase_order.read", "purchase_order.manage")
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/purchase-orders",
                                "/api/purchase-orders/*",
                                "/api/purchase-orders/export/**",
                                "/api/purchase-orders/*/export/**")
                            .hasAnyAuthority("purchase_order.read", "purchase_order.manage", "purchase_order.approve")
                        .requestMatchers(HttpMethod.POST, "/api/purchase-orders/*/approve")
                            .hasAuthority("purchase_order.approve")
                        .requestMatchers("/api/purchase-orders", "/api/purchase-orders/**")
                            .hasAuthority("purchase_order.manage")
                        .requestMatchers(HttpMethod.GET, "/api/grns", "/api/grns/**")
                            .hasAnyAuthority("grn.read", "grn.manage", "purchase_order.read", "purchase_order.manage")
                        .requestMatchers("/api/grns", "/api/grns/**").hasAuthority("grn.manage")
                        .requestMatchers(HttpMethod.GET, "/api/customers", "/api/customers/**")
                            .hasAnyAuthority("customer.read", "customer.manage", "quotation.manage", "sales_order.manage", "project.manage")
                        .requestMatchers("/api/customers", "/api/customers/**").hasAuthority("customer.manage")
                        .requestMatchers(HttpMethod.GET, "/api/quotations", "/api/quotations/**")
                            .hasAnyAuthority("quotation.read", "quotation.manage")
                        .requestMatchers("/api/quotations", "/api/quotations/**").hasAuthority("quotation.manage")
                        .requestMatchers(HttpMethod.GET, "/api/sales-orders", "/api/sales-orders/**")
                            .hasAnyAuthority("sales_order.read", "sales_order.manage")
                        .requestMatchers("/api/sales-orders", "/api/sales-orders/**").hasAuthority("sales_order.manage")
                        .requestMatchers(HttpMethod.GET, "/api/performance", "/api/performance/**")
                            .hasAnyAuthority("analytics.read", "analytics.manage")
                        .requestMatchers("/api/performance", "/api/performance/**").hasAuthority("analytics.manage")
                        .requestMatchers(HttpMethod.GET, "/api/analytics", "/api/analytics/**")
                            .hasAnyAuthority("analytics.read", "analytics.manage")
                        .requestMatchers(HttpMethod.GET, "/api/reports/stock-aging", "/api/reports/stock-aging/**")
                            .hasAnyAuthority("analytics.read", "analytics.manage", "warehouse.read", "warehouse.manage")
                        .requestMatchers("/api/portal/supplier", "/api/portal/supplier/**")
                            .hasAuthority("portal.supplier")
                        .requestMatchers("/api/portal/customer", "/api/portal/customer/**")
                            .hasAuthority("portal.customer")
                        .requestMatchers(HttpMethod.GET, "/api/audit-events", "/api/audit-events/**")
                            .hasAnyAuthority("audit.read", "roles.manage")
                        .requestMatchers(HttpMethod.GET, "/api/dashboard/summary").authenticated()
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
            Environment environment,
            ObjectProvider<LocalTokenValidator> localValidators) {
        NimbusJwtDecoder oidcDecoder = null;
        if (StringUtils.hasText(issuer)) {
            oidcDecoder = NimbusJwtDecoder.withIssuerLocation(issuer).build();
            oidcDecoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                    JwtValidators.createDefaultWithIssuer(issuer), requiredClaims(audience)));
        }

        NimbusJwtDecoder devDecoder = null;
        if (environment.acceptsProfiles(Profiles.of("dev")) && StringUtils.hasText(developmentKey)) {
            byte[] key = developmentKey.getBytes(StandardCharsets.UTF_8);
            if (key.length < 32) {
                throw new IllegalArgumentException("WAREHOUSE_DEV_SIGNING_KEY must contain at least 32 bytes");
            }
            devDecoder = NimbusJwtDecoder.withSecretKey(new SecretKeySpec(key, "HmacSHA256")).build();
            devDecoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                    JwtValidators.createDefaultWithIssuer("soledify-development"), requiredClaims(audience)));
        }

        LocalTokenValidator localValidator = localValidators.getIfAvailable();
        NimbusJwtDecoder localDecoder = null;
        if (localValidator != null && localValidator.signingKey().isPresent()) {
            localDecoder = NimbusJwtDecoder.withSecretKey(localValidator.signingKey().get()).build();
            localDecoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                    JwtValidators.createDefaultWithIssuer(localValidator.issuer()),
                    requiredClaims(audience),
                    localValidator::validate));
        }

        if (oidcDecoder == null && devDecoder == null && localDecoder == null) {
            return token -> { throw new BadJwtException("Warehouse token validation is not configured"); };
        }

        final NimbusJwtDecoder activeOidc = oidcDecoder;
        final NimbusJwtDecoder activeDev = devDecoder;
        final NimbusJwtDecoder activeLocal = localDecoder;
        return token -> {
            String tokenIssuer = extractUnverifiedIssuer(token);
            if (activeLocal != null && localValidator.issuer().equals(tokenIssuer)) {
                return activeLocal.decode(token);
            }
            if (activeDev != null && "soledify-development".equals(tokenIssuer)) {
                return activeDev.decode(token);
            }
            if (activeOidc != null) {
                return activeOidc.decode(token);
            }
            throw new BadJwtException("Unsupported or unconfigured token issuer.");
        };
    }

    private static String extractUnverifiedIssuer(String token) {
        try {
            String iss = SignedJWT.parse(token).getJWTClaimsSet().getIssuer();
            if (!StringUtils.hasText(iss)) {
                throw new BadJwtException("Token is missing issuer claim.");
            }
            return iss;
        } catch (ParseException error) {
            throw new BadJwtException("Malformed JWT.", error);
        }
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
