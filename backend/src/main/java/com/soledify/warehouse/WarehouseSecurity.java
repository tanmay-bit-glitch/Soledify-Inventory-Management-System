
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

        converter.setJwtGrantedAuthoritiesConverter(jwt ->
                claims(jwt, "permissions").stream()
                        .filter(String.class::isInstance)
                        .map(String.class::cast)
                        .filter(permission -> !permission.isBlank())
                        .<GrantedAuthority>map(SimpleGrantedAuthority::new)
                        .toList());

        AuthenticationEntryPoint unauthorized = (request, response, error) -> {
            response.setHeader("WWW-Authenticate", "Bearer");
            problem(response, json, HttpStatus.UNAUTHORIZED,
                    "A valid access token is required.");
        };

        return http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(access -> access
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(
                                "/api/health",
                                "/v3/api-docs/**",
                                "/swagger-ui/**",
                                "/swagger-ui.html"
                        ).permitAll()

                        .requestMatchers(HttpMethod.GET, "/api/forecasts")
                        .hasAnyAuthority("warehouse.read", "warehouse.manage")

                        .requestMatchers(HttpMethod.GET, "/api/insights", "/api/insights/**")
                        .hasAnyAuthority(
                                "warehouse.read", "warehouse.manage",
                                "project.read", "project.manage"
                        )

                        .requestMatchers("/api/workspace")
                        .hasAnyAuthority(
                                "warehouse.read", "warehouse.manage",
                                "project.read", "project.manage",
                                "supplier.read", "supplier.manage",
                                "purchase_order.read",
                                "purchase_order.manage",
                                "purchase_order.approve",
                                "grn.read", "grn.manage",
                                "customer.read", "customer.manage",
                                "quotation.read", "quotation.manage",
                                "sales_order.read", "sales_order.manage",
                                "analytics.read", "analytics.manage",
                                "portal.supplier", "portal.customer"
                        )

                        .requestMatchers(
                                "/api/projects/*/reservations",
                                "/api/projects/*/reservations/**",
                                "/api/projects/*/allocations",
                                "/api/projects/*/allocations/**",
                                "/api/projects/*/dispatches",
                                "/api/projects/*/dispatches/**",
                                "/api/projects/*/bom/*/recommendations",
                                "/api/projects/*/bom/*/recommendations/**"
                        ).hasAnyAuthority("project.read", "project.manage")

                        .requestMatchers(HttpMethod.GET, "/api/projects", "/api/projects/**")
                        .hasAnyAuthority("project.read", "project.manage")

                        .requestMatchers("/api/projects", "/api/projects/**")
                        .hasAuthority("project.manage")

                        .requestMatchers(HttpMethod.GET, "/api/warehouses", "/api/warehouses/**")
                        .hasAnyAuthority("warehouse.read", "warehouse.manage")

                        .requestMatchers("/api/transfers", "/api/transfers/**")
                        .hasAnyAuthority("warehouse.read", "warehouse.manage")

                        // Supplier permissions
                        .requestMatchers(HttpMethod.GET, "/api/suppliers", "/api/suppliers/**")
                        .hasAnyAuthority(
                                "supplier.read",
                                "supplier.manage",
                                "purchase_order.manage"
                        )

                        .requestMatchers("/api/suppliers", "/api/suppliers/**")
                        .hasAuthority("supplier.manage")

                        // Purchase order permissions

                        // Catalogue search: read or manage only
                        .requestMatchers(HttpMethod.GET, "/api/purchase-orders/variants")
                        .hasAnyAuthority(
                                "purchase_order.read",
                                "purchase_order.manage"
                        )

                        // View purchase orders & exports: read, manage or approve
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/purchase-orders",
                                "/api/purchase-orders/*",
                                "/api/purchase-orders/export/**",
                                "/api/purchase-orders/*/export/**"
                        )
                        .hasAnyAuthority(
                                "purchase_order.read",
                                "purchase_order.manage",
                                "purchase_order.approve"
                        )

                        // Approval requires its separate permission
                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/purchase-orders/*/approve"
                        )
                        .hasAuthority("purchase_order.approve")

                        // All other purchase-order operations require manage
                        .requestMatchers(
                                "/api/purchase-orders",
                                "/api/purchase-orders/**"
                        )
                        .hasAuthority("purchase_order.manage")

                        // GRN permissions
                        .requestMatchers(HttpMethod.GET, "/api/grns", "/api/grns/**")
                        .hasAnyAuthority("grn.read", "grn.manage", "purchase_order.read", "purchase_order.manage")
                        .requestMatchers("/api/grns", "/api/grns/**")
                        .hasAuthority("grn.manage")

                        // Customer permissions
                        .requestMatchers(HttpMethod.GET, "/api/customers", "/api/customers/**")
                        .hasAnyAuthority("customer.read", "customer.manage", "quotation.manage", "sales_order.manage", "project.manage")
                        .requestMatchers("/api/customers", "/api/customers/**")
                        .hasAuthority("customer.manage")

                        // Quotation permissions
                        .requestMatchers(HttpMethod.GET, "/api/quotations", "/api/quotations/**")
                        .hasAnyAuthority("quotation.read", "quotation.manage")
                        .requestMatchers("/api/quotations", "/api/quotations/**")
                        .hasAuthority("quotation.manage")

                        // Sales Order permissions
                        .requestMatchers(HttpMethod.GET, "/api/sales-orders", "/api/sales-orders/**")
                        .hasAnyAuthority("sales_order.read", "sales_order.manage")
                        .requestMatchers("/api/sales-orders", "/api/sales-orders/**")
                        .hasAuthority("sales_order.manage")

                        // Performance, Analytics & Stock Reports
                        .requestMatchers(HttpMethod.GET, "/api/performance", "/api/performance/**")
                        .hasAnyAuthority("analytics.read", "analytics.manage")
                        .requestMatchers("/api/performance", "/api/performance/**")
                        .hasAuthority("analytics.manage")

                        .requestMatchers(HttpMethod.GET, "/api/analytics", "/api/analytics/**")
                        .hasAnyAuthority("analytics.read", "analytics.manage")

                        .requestMatchers(HttpMethod.GET, "/api/reports/stock-aging", "/api/reports/stock-aging/**")
                        .hasAnyAuthority("analytics.read", "analytics.manage", "warehouse.read", "warehouse.manage")

                        // Supplier & Customer Portals
                        .requestMatchers("/api/portal/supplier", "/api/portal/supplier/**")
                        .hasAuthority("portal.supplier")
                        .requestMatchers("/api/portal/customer", "/api/portal/customer/**")
                        .hasAuthority("portal.customer")

                        .requestMatchers("/api/warehouses", "/api/warehouses/**")
                        .hasAuthority("warehouse.manage")

                        .anyRequest().denyAll()
                )
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler((request, response, error) ->
                                problem(response, json, HttpStatus.FORBIDDEN,
                                        "You do not have the required permission.")))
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

        } else if (environment.acceptsProfiles(Profiles.of("dev"))
                && StringUtils.hasText(developmentKey)) {

            byte[] key = developmentKey.getBytes(StandardCharsets.UTF_8);

            if (key.length < 32) {
                throw new IllegalArgumentException(
                        "WAREHOUSE_DEV_SIGNING_KEY must contain at least 32 bytes");
            }

            decoder = NimbusJwtDecoder
                    .withSecretKey(new SecretKeySpec(key, "HmacSHA256"))
                    .build();

            issuer = "soledify-development";

        } else {
            return token -> {
                throw new BadJwtException(
                        "Warehouse token validation is not configured");
            };
        }

        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer),
                requiredClaims(audience)
        ));

        return decoder;
    }

    private static OAuth2TokenValidator<Jwt> requiredClaims(String audience) {
        return jwt -> {
            var audiences = claims(jwt, "aud");

            if (audiences.contains(audience)
                    && jwt.getExpiresAt() != null
                    && StringUtils.hasText(jwt.getSubject())
                    && jwt.getSubject().length() <= 160) {
                return OAuth2TokenValidatorResult.success();
            }

            return OAuth2TokenValidatorResult.failure(
                    new OAuth2Error("invalid_token"));
        };
    }

    static Collection<?> claims(Jwt jwt, String name) {
        Object value = jwt.getClaims().get(name);
        return value instanceof Collection<?> collection
                ? collection
                : List.of();
    }

    private static void problem(
            HttpServletResponse response,
            ObjectMapper json,
            HttpStatus status,
            String detail
    ) throws IOException {

        response.setStatus(status.value());
        response.setContentType("application/problem+json");

        json.writeValue(
                response.getOutputStream(),
                ProblemDetail.forStatusAndDetail(status, detail)
        );
    }
}
