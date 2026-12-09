package com.soledify.shared;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

public final class Authz {
    private Authz() {}

    public static void require(JwtAuthenticationToken auth, String permission) {
        if (!has(auth, permission)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Missing permission: " + permission);
        }
    }

    public static void requireAny(JwtAuthenticationToken auth, String message, String... permissions) {
        var allowed = Arrays.asList(permissions);
        boolean ok = auth.getAuthorities().stream()
                .anyMatch(a -> allowed.contains(a.getAuthority()));
        if (!ok) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, message);
        }
    }

    public static boolean has(JwtAuthenticationToken auth, String permission) {
        return auth.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals(permission));
    }

    public static Long longClaim(JwtAuthenticationToken auth, String name) {
        Jwt jwt = auth.getToken();
        Object value = jwt.getClaims().get(name);
        if (value instanceof Number number) {
            long id = number.longValue();
            return id > 0 ? id : null;
        }
        if (value instanceof String str && !str.isBlank()) {
            try {
                long id = Long.parseLong(str.strip());
                return id > 0 ? id : null;
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    public static List<Long> longListClaim(JwtAuthenticationToken auth, String name) {
        Object value = auth.getToken().getClaims().get(name);
        if (value instanceof Collection<?> col) {
            return col.stream()
                    .filter(Number.class::isInstance)
                    .map(v -> ((Number) v).longValue())
                    .filter(id -> id > 0)
                    .distinct()
                    .toList();
        }
        return List.of();
    }
}
