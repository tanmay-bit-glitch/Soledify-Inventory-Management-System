package com.soledify.auth;

import com.soledify.audit.AuditEventPublisher;
import com.soledify.audit.SecurityAuditEvent;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static com.soledify.auth.AuthModels.*;

/**
 * Business logic for user lifecycle, role assignment, permission mapping, and warehouse/project scope administration.
 */
@Service
class RbacAdminService {
    private final AuthRepository repository;
    private final PasswordEncoder passwordEncoder;
    private final AuditEventPublisher audit;

    RbacAdminService(AuthRepository repository, PasswordEncoder passwordEncoder, AuditEventPublisher audit) {
        this.repository = repository;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    Page<DirectoryUser> directory(String search, int page, int size) {
        long total = repository.countDirectory(search);
        return new Page<>(repository.directory(search, page, size), total, page, size);
    }

    @Transactional(readOnly = true)
    Page<UserSummary> listUsers(String search, Boolean active, String roleCode, int page, int size) {
        long total = repository.countUsers(search, active, roleCode);
        var items = repository.listUsers(search, active, roleCode, page, size).stream()
                .map(u -> new UserSummary(
                        u.id(),
                        u.subject(),
                        u.username(),
                        u.email(),
                        u.displayName(),
                        u.active(),
                        u.mustChangePassword(),
                        u.version(),
                        u.lastLoginAt(),
                        repository.findUserRoles(u.id(), false).stream().map(RoleSummary::code).toList(),
                        repository.findUserWarehouseScopes(u.id()),
                        repository.findUserProjectScopes(u.id())))
                .toList();
        return new Page<>(items, total, page, size);
    }

    @Transactional(readOnly = true)
    UserDetail getUser(long id) {
        var user = repository.findUserById(id, false).orElseThrow(RbacAdminService::userNotFound);
        return toUserDetail(user);
    }

    @Transactional
    UserDetail createUser(CreateUserRequest input, String actor) {
        List<Long> roleIds = distinctPositive(input.roleIds());
        List<Long> warehouseIds = distinctPositive(input.warehouseIds());
        List<Long> projectIds = distinctPositive(input.projectIds());

        validateRolesExistAndActive(roleIds);
        validateWarehousesAndProjectsExist(warehouseIds, projectIds);

        String username = input.username().strip();
        String email = input.email().strip();
        String displayName = input.displayName().strip();
        String subject = "usr-" + UUID.randomUUID();
        boolean mustChange = input.mustChangePassword() == null || input.mustChangePassword();

        long userId;
        try {
            userId = repository.insertUser(
                    subject, username, email, displayName,
                    passwordEncoder.encode(input.initialPassword()), mustChange, actor);
        } catch (DuplicateKeyException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Username or email is already in use.");
        }

        repository.replaceUserRoles(userId, roleIds, actor);
        repository.replaceUserScopes(userId, warehouseIds, projectIds, actor);

        audit.publish(SecurityAuditEvent.of(
                actor, "USER_ADMIN", "USER_CREATED", "USER", Long.toString(userId), "SUCCESS",
                "Created user account " + username + ".",
                Map.of("subject", subject, "roleCount", roleIds.size(), "warehouseScopes", warehouseIds.size(), "projectScopes", projectIds.size())));
        return getUser(userId);
    }

    @Transactional
    UserDetail updateUser(long id, UpdateUserRequest input, String actor) {
        var current = repository.findUserById(id, true).orElseThrow(RbacAdminService::userNotFound);
        checkVersion(current.version(), input.version());
        try {
            repository.updateUserDetails(id, input.displayName().strip(), input.email().strip());
        } catch (DuplicateKeyException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email address is already in use.");
        }
        audit.publish(SecurityAuditEvent.of(
                actor, "USER_ADMIN", "USER_UPDATED", "USER", Long.toString(id), "SUCCESS",
                "Updated user profile details.", Map.of("targetSubject", current.subject())));
        return getUser(id);
    }

    @Transactional
    UserDetail disableUser(long id, VersionRequest input, String actor) {
        repository.lockRoleByCode("SUPER_ADMIN");
        var current = repository.findUserById(id, true).orElseThrow(RbacAdminService::userNotFound);
        checkVersion(current.version(), input.version());
        if (current.subject().equals(actor)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Administrators cannot disable their own account.");
        }
        if (current.active() && repository.userHasActiveSuperAdmin(id) && repository.countActiveSuperAdmins() <= 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cannot disable the last active SUPER_ADMIN account.");
        }
        repository.disableUser(id, actor);
        repository.revokeAllUserRefreshTokens(id, "USER_DISABLED");
        audit.publish(SecurityAuditEvent.of(
                actor, "USER_ADMIN", "USER_DISABLED", "USER", Long.toString(id), "SUCCESS",
                "Disabled user account and invalidated active sessions.", Map.of("targetSubject", current.subject())));
        return getUser(id);
    }

    @Transactional
    UserDetail enableUser(long id, VersionRequest input, String actor) {
        var current = repository.findUserById(id, true).orElseThrow(RbacAdminService::userNotFound);
        checkVersion(current.version(), input.version());
        repository.enableUser(id);
        audit.publish(SecurityAuditEvent.of(
                actor, "USER_ADMIN", "USER_ENABLED", "USER", Long.toString(id), "SUCCESS",
                "Enabled user account.", Map.of("targetSubject", current.subject())));
        return getUser(id);
    }

    @Transactional
    UserDetail assignRoles(long id, AssignRolesRequest input, String actor) {
        repository.lockRoleByCode("SUPER_ADMIN");
        var current = repository.findUserById(id, true).orElseThrow(RbacAdminService::userNotFound);
        checkVersion(current.version(), input.version());
        List<Long> roleIds = distinctPositive(input.roleIds());
        var roles = validateRolesExistAndActive(roleIds);

        boolean keepsSuperAdmin = roles.stream().anyMatch(r -> "SUPER_ADMIN".equals(r.code()));
        if (current.subject().equals(actor) && !keepsSuperAdmin) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Administrators cannot remove SUPER_ADMIN from their own account.");
        }
        if (repository.userHasActiveSuperAdmin(id) && !keepsSuperAdmin && repository.countActiveSuperAdmins() <= 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cannot remove SUPER_ADMIN from the last active administrator.");
        }

        repository.replaceUserRoles(id, roleIds, actor);
        repository.incrementTokenVersion(id);
        audit.publish(SecurityAuditEvent.of(
                actor, "USER_ADMIN", "USER_ROLES_UPDATED", "USER", Long.toString(id), "SUCCESS",
                "Updated user role assignments and incremented token version.",
                Map.of("targetSubject", current.subject(), "roles", roles.stream().map(RoleSummary::code).toList())));
        return getUser(id);
    }

    @Transactional
    UserDetail assignScopes(long id, AssignScopesRequest input, String actor) {
        var current = repository.findUserById(id, true).orElseThrow(RbacAdminService::userNotFound);
        checkVersion(current.version(), input.version());
        List<Long> warehouseIds = distinctPositive(input.warehouseIds());
        List<Long> projectIds = distinctPositive(input.projectIds());
        validateWarehousesAndProjectsExist(warehouseIds, projectIds);

        repository.replaceUserScopes(id, warehouseIds, projectIds, actor);
        repository.incrementTokenVersion(id);
        audit.publish(SecurityAuditEvent.of(
                actor, "USER_ADMIN", "USER_SCOPES_UPDATED", "USER", Long.toString(id), "SUCCESS",
                "Updated warehouse and project scopes and incremented token version.",
                Map.of("targetSubject", current.subject(), "warehouseIds", warehouseIds, "projectIds", projectIds)));
        return getUser(id);
    }

    @Transactional
    void resetPassword(long id, ResetPasswordRequest input, String actor) {
        var current = repository.findUserById(id, true).orElseThrow(RbacAdminService::userNotFound);
        checkVersion(current.version(), input.version());
        repository.updatePassword(id, passwordEncoder.encode(input.temporaryPassword()), input.mustChangePassword());
        repository.revokeAllUserRefreshTokens(id, "ADMIN_RESET");
        audit.publish(SecurityAuditEvent.of(
                actor, "USER_ADMIN", "PASSWORD_RESET", "USER", Long.toString(id), "SUCCESS",
                "Administrator reset password and invalidated active sessions.",
                Map.of("targetSubject", current.subject(), "mustChangePassword", input.mustChangePassword())));
    }

    @Transactional(readOnly = true)
    Page<RoleSummary> listRoles(int page, int size) {
        return new Page<>(repository.listRoles(page, size), repository.countRoles(), page, size);
    }

    @Transactional(readOnly = true)
    RoleDetail getRole(long id) {
        return repository.findRoleDetailById(id, false)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Role not found."));
    }

    @Transactional
    RoleDetail createRole(CreateRoleRequest input, String actor) {
        List<String> permissionCodes = distinctStrings(input.permissionCodes());
        List<Long> permissionIds = validatePermissionCodes(permissionCodes);
        long roleId;
        try {
            roleId = repository.insertRole(input.code().strip(), input.name().strip(),
                    input.description() == null ? null : input.description().strip());
        } catch (DuplicateKeyException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Role code already exists.");
        }
        repository.replaceRolePermissions(roleId, permissionIds);
        audit.publish(SecurityAuditEvent.of(
                actor, "RBAC_ADMIN", "ROLE_CREATED", "ROLE", Long.toString(roleId), "SUCCESS",
                "Created configurable role " + input.code().strip() + ".",
                Map.of("roleCode", input.code().strip(), "permissions", permissionCodes)));
        return getRole(roleId);
    }

    @Transactional
    RoleDetail updateRole(long id, UpdateRoleRequest input, String actor) {
        var current = repository.findRoleDetailById(id, true)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Role not found."));
        if (current.version() != input.version()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Role changed. Reload before editing.");
        }
        if ("SUPER_ADMIN".equals(current.code()) && !input.active()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The SUPER_ADMIN system role cannot be deactivated.");
        }
        List<String> permissionCodes = distinctStrings(input.permissionCodes());
        List<Long> permissionIds = validatePermissionCodes(permissionCodes);

        repository.updateRole(id, input.name().strip(),
                input.description() == null ? null : input.description().strip(), input.active());
        repository.replaceRolePermissions(id, permissionIds);
        int affectedUsers = repository.incrementTokenVersionForRoleUsers(id);

        audit.publish(SecurityAuditEvent.of(
                actor, "RBAC_ADMIN", "ROLE_PERMISSIONS_UPDATED", "ROLE", Long.toString(id), "SUCCESS",
                "Updated role metadata and DB permission assignments.",
                Map.of("roleCode", current.code(), "active", input.active(), "permissions", permissionCodes, "affectedUsers", affectedUsers)));
        return getRole(id);
    }

    @Transactional(readOnly = true)
    List<PermissionItem> listPermissions() {
        return repository.listPermissions();
    }

    private UserDetail toUserDetail(AuthRepository.UserRow u) {
        return new UserDetail(
                u.id(),
                u.subject(),
                u.username(),
                u.email(),
                u.displayName(),
                u.active(),
                u.mustChangePassword(),
                u.tokenVersion(),
                u.version(),
                u.lastLoginAt(),
                u.disabledAt(),
                u.disabledBy(),
                u.createdBy(),
                u.createdAt(),
                u.updatedAt(),
                repository.findUserRoles(u.id(), false),
                repository.findUserActivePermissionCodes(u.id()),
                repository.findUserWarehouseScopes(u.id()),
                repository.findUserProjectScopes(u.id()));
    }

    private List<RoleSummary> validateRolesExistAndActive(List<Long> roleIds) {
        var roles = repository.findRolesByIds(roleIds);
        if (roles.size() != roleIds.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "One or more selected roles do not exist.");
        }
        if (roles.stream().anyMatch(role -> !role.active())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Inactive roles cannot be assigned.");
        }
        return roles;
    }

    private List<Long> validatePermissionCodes(List<String> codes) {
        var ids = repository.findPermissionIdsByCodes(codes);
        if (ids.size() != codes.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "One or more permission codes do not exist.");
        }
        return ids;
    }

    private void validateWarehousesAndProjectsExist(List<Long> warehouseIds, List<Long> projectIds) {
        if (!warehouseIds.isEmpty() && repository.countExistingWarehouses(warehouseIds) != warehouseIds.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "One or more warehouse scope IDs do not exist.");
        }
        if (!projectIds.isEmpty() && repository.countExistingProjects(projectIds) != projectIds.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "One or more project scope IDs do not exist.");
        }
    }

    private static List<Long> distinctPositive(List<Long> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream().distinct().sorted().toList();
    }

    private static List<String> distinctStrings(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream().map(String::strip).distinct().sorted().toList();
    }

    private static void checkVersion(long current, long provided) {
        if (current != provided) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "User changed. Reload before editing.");
        }
    }

    private static ResponseStatusException userNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found.");
    }
}
