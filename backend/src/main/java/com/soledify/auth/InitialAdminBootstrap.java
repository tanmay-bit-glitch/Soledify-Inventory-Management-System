package com.soledify.auth;

import com.soledify.audit.AuditEventPublisher;
import com.soledify.audit.SecurityAuditEvent;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Controlled, repeatable first-administrator bootstrap triggered only when explicit
 * environment/config inputs are provided and no SUPER_ADMIN account exists yet.
 */
@Component
class InitialAdminBootstrap implements ApplicationRunner {
    private static final Logger LOG = LoggerFactory.getLogger(InitialAdminBootstrap.class);

    private final AuthRepository repository;
    private final PasswordEncoder passwordEncoder;
    private final AuditEventPublisher audit;
    private final String username;
    private final String email;
    private final String password;
    private final String displayName;

    InitialAdminBootstrap(
            AuthRepository repository,
            PasswordEncoder passwordEncoder,
            AuditEventPublisher audit,
            @Value("${SOLEDIFY_BOOTSTRAP_ADMIN_USERNAME:}") String username,
            @Value("${SOLEDIFY_BOOTSTRAP_ADMIN_EMAIL:}") String email,
            @Value("${SOLEDIFY_BOOTSTRAP_ADMIN_PASSWORD:}") String password,
            @Value("${SOLEDIFY_BOOTSTRAP_ADMIN_DISPLAY_NAME:System Administrator}") String displayName) {
        this.repository = repository;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
        this.username = username == null ? "" : username.strip();
        this.email = email == null ? "" : email.strip();
        this.password = password == null ? "" : password;
        this.displayName = StringUtils.hasText(displayName) ? displayName.strip() : "System Administrator";
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        bootstrap();
    }

    boolean bootstrap() {
        boolean hasUser = StringUtils.hasText(username);
        boolean hasEmail = StringUtils.hasText(email);
        boolean hasPass = StringUtils.hasText(password);

        if (!hasUser && !hasEmail && !hasPass) {
            return false;
        }
        if (!hasUser || !hasEmail || !hasPass) {
            throw new IllegalStateException(
                    "Incomplete bootstrap configuration: set SOLEDIFY_BOOTSTRAP_ADMIN_USERNAME, "
                            + "SOLEDIFY_BOOTSTRAP_ADMIN_EMAIL, and SOLEDIFY_BOOTSTRAP_ADMIN_PASSWORD together.");
        }
        if (password.length() < 12) {
            throw new IllegalStateException("SOLEDIFY_BOOTSTRAP_ADMIN_PASSWORD must be at least 12 characters.");
        }

        var superAdminRole = repository.findRoleByCode("SUPER_ADMIN")
                .filter(AuthModels.RoleSummary::active)
                .orElseThrow(() -> new IllegalStateException(
                        "Cannot bootstrap administrator: active SUPER_ADMIN role does not exist in roles table."));

        if (repository.countAnySuperAdmins() > 0) {
            LOG.info("Initial SUPER_ADMIN bootstrap skipped: an administrator account already exists.");
            return false;
        }

        if (repository.findUserByIdentifier(username).isPresent()
                || repository.findUserByIdentifier(email).isPresent()) {
            throw new IllegalStateException(
                    "Bootstrap aborted: a user with that username or email already exists; refusing to overwrite or elevate.");
        }

        String subject = "usr-admin-" + UUID.randomUUID();
        long userId = repository.insertUser(
                subject, username, email, displayName,
                passwordEncoder.encode(password), true, "bootstrap");
        repository.replaceUserRoles(userId, List.of(superAdminRole.id()), "bootstrap");

        audit.publish(SecurityAuditEvent.of(
                "bootstrap", "USER_ADMIN", "INITIAL_ADMIN_BOOTSTRAPPED", "USER", Long.toString(userId), "SUCCESS",
                "Bootstrapped initial SUPER_ADMIN account.", Map.of("subject", subject, "username", username)));
        LOG.info("Bootstrapped initial SUPER_ADMIN user subject={} username={}", subject, username);
        return true;
    }
}
