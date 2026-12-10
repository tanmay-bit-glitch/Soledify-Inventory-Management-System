package com.soledify.auth;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

/**
 * JDBC persistence layer for V12 identity, RBAC, scope, and refresh-token tables.
 */
@Repository
class AuthRepository {
    record UserRow(
            long id,
            String subject,
            String username,
            String email,
            String displayName,
            String passwordHash,
            boolean active,
            long tokenVersion,
            boolean mustChangePassword,
            long version,
            Instant lastLoginAt,
            Instant disabledAt,
            String disabledBy,
            String createdBy,
            Instant createdAt,
            Instant updatedAt) {}

    record TokenState(String subject, boolean active, long tokenVersion) {}

    record RefreshTokenRow(
            long id,
            long userId,
            String familyId,
            String tokenHash,
            Instant issuedAt,
            Instant expiresAt,
            Instant revokedAt,
            String revokedReason,
            Long replacedById) {}

    private static final RowMapper<UserRow> USER_MAPPER = (r, i) -> new UserRow(
            r.getLong("id"),
            r.getString("subject"),
            r.getString("username"),
            r.getString("email"),
            r.getString("display_name"),
            r.getString("password_hash"),
            r.getBoolean("active"),
            r.getLong("token_version"),
            r.getBoolean("must_change_password"),
            r.getLong("version"),
            toInstant(r.getObject("last_login_at", LocalDateTime.class)),
            toInstant(r.getObject("disabled_at", LocalDateTime.class)),
            r.getString("disabled_by"),
            r.getString("created_by"),
            toInstant(r.getObject("created_at", LocalDateTime.class)),
            toInstant(r.getObject("updated_at", LocalDateTime.class)));

    private static final RowMapper<AuthModels.RoleSummary> ROLE_MAPPER = (r, i) -> new AuthModels.RoleSummary(
            r.getLong("id"),
            r.getString("code"),
            r.getString("name"),
            r.getString("description"),
            r.getBoolean("system_role"),
            r.getBoolean("active"),
            r.getLong("version"),
            toInstant(r.getObject("updated_at", LocalDateTime.class)));

    private final JdbcClient db;

    AuthRepository(JdbcClient db) {
        this.db = db;
    }

    Optional<UserRow> findUserByIdentifier(String identifier) {
        String key = identifier.strip();
        return db.sql("SELECT * FROM users WHERE username = :key OR email = :key")
                .param("key", key)
                .query(USER_MAPPER)
                .optional();
    }

    Optional<UserRow> findUserById(long id, boolean lock) {
        return db.sql("SELECT * FROM users WHERE id = :id" + (lock ? " FOR UPDATE" : ""))
                .param("id", id)
                .query(USER_MAPPER)
                .optional();
    }

    Optional<TokenState> findTokenState(long userId) {
        return db.sql("SELECT subject, active, token_version FROM users WHERE id = :id")
                .param("id", userId)
                .query((r, i) -> new TokenState(r.getString("subject"), r.getBoolean("active"), r.getLong("token_version")))
                .optional();
    }

    List<AuthModels.DirectoryUser> directory(String search, int page, int size) {
        String term = search == null ? "" : search.strip();
        return db.sql("""
                SELECT id, subject, display_name
                FROM users
                WHERE active = TRUE
                  AND LOCATE(:search, CONCAT_WS(' ', subject, username, display_name)) > 0
                ORDER BY display_name, id
                LIMIT :size OFFSET :offset
                """)
                .param("search", term)
                .param("size", size)
                .param("offset", (long) page * size)
                .query((r, i) -> new AuthModels.DirectoryUser(r.getLong("id"), r.getString("subject"), r.getString("display_name")))
                .list();
    }

    long countDirectory(String search) {
        String term = search == null ? "" : search.strip();
        return db.sql("""
                SELECT COUNT(*)
                FROM users
                WHERE active = TRUE
                  AND LOCATE(:search, CONCAT_WS(' ', subject, username, display_name)) > 0
                """)
                .param("search", term)
                .query(Long.class)
                .single();
    }

    List<UserRow> listUsers(String search, Boolean active, String roleCode, int page, int size) {
        var params = userFilterParams(search, active, roleCode);
        String from = userFilterClause(roleCode);
        return db.sql("SELECT u.* " + from + " ORDER BY u.display_name, u.id LIMIT :size OFFSET :offset")
                .params(params)
                .param("size", size)
                .param("offset", (long) page * size)
                .query(USER_MAPPER)
                .list();
    }

    long countUsers(String search, Boolean active, String roleCode) {
        var params = userFilterParams(search, active, roleCode);
        String from = userFilterClause(roleCode);
        return db.sql("SELECT COUNT(*) " + from).params(params).query(Long.class).single();
    }

    private static String userFilterClause(String roleCode) {
        String roleFilter = roleCode == null || roleCode.isBlank()
                ? ""
                : " AND EXISTS (SELECT 1 FROM user_roles ur JOIN roles r ON r.id = ur.role_id WHERE ur.user_id = u.id AND r.code = :roleCode)";
        return """
                FROM users u
                WHERE LOCATE(:search, CONCAT_WS(' ', u.subject, u.username, u.email, u.display_name)) > 0
                  AND (:active IS NULL OR u.active = :active)
                """ + roleFilter;
    }

    private static HashMap<String, Object> userFilterParams(String search, Boolean active, String roleCode) {
        var params = new HashMap<String, Object>();
        params.put("search", search == null ? "" : search.strip());
        params.put("active", active);
        if (roleCode != null && !roleCode.isBlank()) {
            params.put("roleCode", roleCode.strip());
        }
        return params;
    }

    long insertUser(String subject, String username, String email, String displayName,
            String passwordHash, boolean mustChangePassword, String createdBy) {
        var key = new GeneratedKeyHolder();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        db.sql("""
                INSERT INTO users (subject, username, email, display_name, password_hash, active, token_version,
                    must_change_password, version, created_by, created_at, updated_at)
                VALUES (:subject, :username, :email, :displayName, :passwordHash, TRUE, 1,
                    :mustChangePassword, 0, :createdBy, :now, :now)
                """)
                .param("subject", subject)
                .param("username", username)
                .param("email", email)
                .param("displayName", displayName)
                .param("passwordHash", passwordHash)
                .param("mustChangePassword", mustChangePassword)
                .param("createdBy", createdBy)
                .param("now", utc(now))
                .update(key, "id");
        return key.getKey().longValue();
    }

    void updateUserDetails(long userId, String displayName, String email) {
        db.sql("""
                UPDATE users
                SET display_name = :displayName, email = :email, updated_at = UTC_TIMESTAMP(6), version = version + 1
                WHERE id = :id
                """)
                .param("displayName", displayName)
                .param("email", email)
                .param("id", userId)
                .update();
    }

    void updateLastLogin(long userId) {
        db.sql("UPDATE users SET last_login_at = UTC_TIMESTAMP(6) WHERE id = :id")
                .param("id", userId)
                .update();
    }

    void disableUser(long userId, String actor) {
        db.sql("""
                UPDATE users
                SET active = FALSE, disabled_at = UTC_TIMESTAMP(6), disabled_by = :actor,
                    token_version = token_version + 1, updated_at = UTC_TIMESTAMP(6), version = version + 1
                WHERE id = :id
                """)
                .param("actor", actor)
                .param("id", userId)
                .update();
    }

    void enableUser(long userId) {
        db.sql("""
                UPDATE users
                SET active = TRUE, disabled_at = NULL, disabled_by = NULL,
                    updated_at = UTC_TIMESTAMP(6), version = version + 1
                WHERE id = :id
                """)
                .param("id", userId)
                .update();
    }

    void updatePassword(long userId, String passwordHash, boolean mustChangePassword) {
        db.sql("""
                UPDATE users
                SET password_hash = :hash, must_change_password = :mustChange,
                    token_version = token_version + 1, updated_at = UTC_TIMESTAMP(6), version = version + 1
                WHERE id = :id
                """)
                .param("hash", passwordHash)
                .param("mustChange", mustChangePassword)
                .param("id", userId)
                .update();
    }

    void incrementTokenVersion(long userId) {
        db.sql("""
                UPDATE users
                SET token_version = token_version + 1, updated_at = UTC_TIMESTAMP(6), version = version + 1
                WHERE id = :id
                """)
                .param("id", userId)
                .update();
    }

    int incrementTokenVersionForRoleUsers(long roleId) {
        return db.sql("""
                UPDATE users
                SET token_version = token_version + 1, updated_at = UTC_TIMESTAMP(6)
                WHERE id IN (SELECT user_id FROM user_roles WHERE role_id = :roleId)
                """)
                .param("roleId", roleId)
                .update();
    }

    List<AuthModels.RoleSummary> findUserRoles(long userId, boolean activeOnly) {
        String filter = activeOnly ? " AND r.active = TRUE" : "";
        return db.sql("""
                SELECT r.*
                FROM roles r
                JOIN user_roles ur ON ur.role_id = r.id
                WHERE ur.user_id = :userId
                """ + filter + " ORDER BY r.code")
                .param("userId", userId)
                .query(ROLE_MAPPER)
                .list();
    }

    List<String> findUserActivePermissionCodes(long userId) {
        return db.sql("""
                SELECT DISTINCT p.code
                FROM permissions p
                JOIN role_permissions rp ON rp.permission_id = p.id
                JOIN roles r ON r.id = rp.role_id
                JOIN user_roles ur ON ur.role_id = r.id
                WHERE ur.user_id = :userId AND r.active = TRUE
                ORDER BY p.code
                """)
                .param("userId", userId)
                .query(String.class)
                .list();
    }

    List<Long> findUserWarehouseScopes(long userId) {
        return db.sql("SELECT warehouse_id FROM user_warehouse_scopes WHERE user_id = :userId ORDER BY warehouse_id")
                .param("userId", userId)
                .query(Long.class)
                .list();
    }

    List<Long> findUserProjectScopes(long userId) {
        return db.sql("SELECT project_id FROM user_project_scopes WHERE user_id = :userId ORDER BY project_id")
                .param("userId", userId)
                .query(Long.class)
                .list();
    }

    void replaceUserRoles(long userId, List<Long> roleIds, String assignedBy) {
        db.sql("DELETE FROM user_roles WHERE user_id = :userId").param("userId", userId).update();
        for (Long roleId : roleIds) {
            db.sql("""
                    INSERT INTO user_roles (user_id, role_id, assigned_by, assigned_at)
                    VALUES (:userId, :roleId, :assignedBy, UTC_TIMESTAMP(6))
                    """)
                    .param("userId", userId)
                    .param("roleId", roleId)
                    .param("assignedBy", assignedBy)
                    .update();
        }
    }

    void replaceUserScopes(long userId, List<Long> warehouseIds, List<Long> projectIds, String assignedBy) {
        db.sql("DELETE FROM user_warehouse_scopes WHERE user_id = :userId").param("userId", userId).update();
        for (Long wid : warehouseIds) {
            db.sql("""
                    INSERT INTO user_warehouse_scopes (user_id, warehouse_id, assigned_by, assigned_at)
                    VALUES (:userId, :wid, :assignedBy, UTC_TIMESTAMP(6))
                    """)
                    .param("userId", userId)
                    .param("wid", wid)
                    .param("assignedBy", assignedBy)
                    .update();
        }
        db.sql("DELETE FROM user_project_scopes WHERE user_id = :userId").param("userId", userId).update();
        for (Long pid : projectIds) {
            db.sql("""
                    INSERT INTO user_project_scopes (user_id, project_id, assigned_by, assigned_at)
                    VALUES (:userId, :pid, :assignedBy, UTC_TIMESTAMP(6))
                    """)
                    .param("userId", userId)
                    .param("pid", pid)
                    .param("assignedBy", assignedBy)
                    .update();
        }
    }

    void lockRoleByCode(String code) {
        db.sql("SELECT id FROM roles WHERE code = :code FOR UPDATE")
                .param("code", code)
                .query(Long.class)
                .optional();
    }

    long countActiveSuperAdmins() {
        return db.sql("""
                SELECT u.id
                FROM users u
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                WHERE u.active = TRUE AND r.code = 'SUPER_ADMIN' AND r.active = TRUE
                ORDER BY u.id
                FOR UPDATE
                """)
                .query(Long.class)
                .list()
                .size();
    }

    long countAnySuperAdmins() {
        return db.sql("""
                SELECT COUNT(DISTINCT ur.user_id)
                FROM user_roles ur
                JOIN roles r ON r.id = ur.role_id
                WHERE r.code = 'SUPER_ADMIN'
                """)
                .query(Long.class)
                .single();
    }

    boolean userHasActiveSuperAdmin(long userId) {
        return db.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM users u
                    JOIN user_roles ur ON ur.user_id = u.id
                    JOIN roles r ON r.id = ur.role_id
                    WHERE u.id = :id AND u.active = TRUE AND r.code = 'SUPER_ADMIN' AND r.active = TRUE
                )
                """)
                .param("id", userId)
                .query(Boolean.class)
                .single();
    }

    List<AuthModels.RoleSummary> findRolesByIds(List<Long> roleIds) {
        if (roleIds.isEmpty()) {
            return List.of();
        }
        return db.sql("SELECT * FROM roles WHERE id IN (:ids) ORDER BY id")
                .param("ids", roleIds)
                .query(ROLE_MAPPER)
                .list();
    }

    Optional<AuthModels.RoleSummary> findRoleByCode(String code) {
        return db.sql("SELECT * FROM roles WHERE code = :code")
                .param("code", code)
                .query(ROLE_MAPPER)
                .optional();
    }

    Optional<AuthModels.RoleDetail> findRoleDetailById(long id, boolean lock) {
        var summary = db.sql("SELECT * FROM roles WHERE id = :id" + (lock ? " FOR UPDATE" : ""))
                .param("id", id)
                .query((r, i) -> new Object[] {
                        ROLE_MAPPER.mapRow(r, i),
                        toInstant(r.getObject("created_at", LocalDateTime.class))
                })
                .optional();
        if (summary.isEmpty()) {
            return Optional.empty();
        }
        var role = (AuthModels.RoleSummary) summary.get()[0];
        var createdAt = (Instant) summary.get()[1];
        List<String> perms = db.sql("""
                SELECT p.code
                FROM permissions p
                JOIN role_permissions rp ON rp.permission_id = p.id
                WHERE rp.role_id = :roleId
                ORDER BY p.code
                """)
                .param("roleId", id)
                .query(String.class)
                .list();
        return Optional.of(new AuthModels.RoleDetail(
                role.id(), role.code(), role.name(), role.description(),
                role.systemRole(), role.active(), role.version(),
                createdAt, role.updatedAt(), perms));
    }

    List<AuthModels.RoleSummary> listRoles(int page, int size) {
        return db.sql("SELECT * FROM roles ORDER BY system_role DESC, code LIMIT :size OFFSET :offset")
                .param("size", size)
                .param("offset", (long) page * size)
                .query(ROLE_MAPPER)
                .list();
    }

    long countRoles() {
        return db.sql("SELECT COUNT(*) FROM roles").query(Long.class).single();
    }

    long insertRole(String code, String name, String description) {
        var key = new GeneratedKeyHolder();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        db.sql("""
                INSERT INTO roles (code, name, description, system_role, active, version, created_at, updated_at)
                VALUES (:code, :name, :description, FALSE, TRUE, 0, :now, :now)
                """)
                .param("code", code)
                .param("name", name)
                .param("description", description)
                .param("now", utc(now))
                .update(key, "id");
        return key.getKey().longValue();
    }

    void updateRole(long roleId, String name, String description, boolean active) {
        db.sql("""
                UPDATE roles
                SET name = :name, description = :description, active = :active,
                    updated_at = UTC_TIMESTAMP(6), version = version + 1
                WHERE id = :id
                """)
                .param("name", name)
                .param("description", description)
                .param("active", active)
                .param("id", roleId)
                .update();
    }

    List<AuthModels.PermissionItem> listPermissions() {
        return db.sql("SELECT id, code, name, description, module FROM permissions ORDER BY module, code")
                .query((r, i) -> new AuthModels.PermissionItem(
                        r.getLong("id"), r.getString("code"), r.getString("name"),
                        r.getString("description"), r.getString("module")))
                .list();
    }

    List<Long> findPermissionIdsByCodes(List<String> codes) {
        if (codes.isEmpty()) {
            return List.of();
        }
        return db.sql("SELECT id FROM permissions WHERE code IN (:codes) ORDER BY id")
                .param("codes", codes)
                .query(Long.class)
                .list();
    }

    void replaceRolePermissions(long roleId, List<Long> permissionIds) {
        db.sql("DELETE FROM role_permissions WHERE role_id = :roleId").param("roleId", roleId).update();
        for (Long pid : permissionIds) {
            db.sql("""
                    INSERT INTO role_permissions (role_id, permission_id, assigned_at)
                    VALUES (:roleId, :pid, UTC_TIMESTAMP(6))
                    """)
                    .param("roleId", roleId)
                    .param("pid", pid)
                    .update();
        }
    }

    long countExistingWarehouses(List<Long> warehouseIds) {
        if (warehouseIds.isEmpty()) {
            return 0;
        }
        return db.sql("SELECT COUNT(*) FROM warehouses WHERE id IN (:ids)")
                .param("ids", warehouseIds)
                .query(Long.class)
                .single();
    }

    long countExistingProjects(List<Long> projectIds) {
        if (projectIds.isEmpty()) {
            return 0;
        }
        return db.sql("SELECT COUNT(*) FROM projects WHERE id IN (:ids)")
                .param("ids", projectIds)
                .query(Long.class)
                .single();
    }

    long insertRefreshToken(long userId, String familyId, String tokenHash, Instant issuedAt,
            Instant expiresAt, String ip, String userAgent) {
        var key = new GeneratedKeyHolder();
        db.sql("""
                INSERT INTO refresh_tokens (user_id, family_id, token_hash, issued_at, expires_at, created_ip, user_agent)
                VALUES (:userId, :familyId, :tokenHash, :issuedAt, :expiresAt, :ip, :userAgent)
                """)
                .param("userId", userId)
                .param("familyId", familyId)
                .param("tokenHash", tokenHash)
                .param("issuedAt", utc(issuedAt))
                .param("expiresAt", utc(expiresAt))
                .param("ip", truncate(ip, 64))
                .param("userAgent", truncate(userAgent, 240))
                .update(key, "id");
        return key.getKey().longValue();
    }

    Optional<RefreshTokenRow> findRefreshTokenForUpdate(String tokenHash) {
        return db.sql("SELECT * FROM refresh_tokens WHERE token_hash = :hash FOR UPDATE")
                .param("hash", tokenHash)
                .query((r, i) -> new RefreshTokenRow(
                        r.getLong("id"),
                        r.getLong("user_id"),
                        r.getString("family_id"),
                        r.getString("token_hash"),
                        toInstant(r.getObject("issued_at", LocalDateTime.class)),
                        toInstant(r.getObject("expires_at", LocalDateTime.class)),
                        toInstant(r.getObject("revoked_at", LocalDateTime.class)),
                        r.getString("revoked_reason"),
                        r.getObject("replaced_by_id", Long.class)))
                .optional();
    }

    void markRefreshTokenRotated(long oldId, long newId) {
        db.sql("""
                UPDATE refresh_tokens
                SET revoked_at = UTC_TIMESTAMP(6), revoked_reason = 'ROTATED', replaced_by_id = :newId
                WHERE id = :oldId
                """)
                .param("newId", newId)
                .param("oldId", oldId)
                .update();
    }

    void revokeRefreshToken(long id, String reason) {
        db.sql("""
                UPDATE refresh_tokens
                SET revoked_at = COALESCE(revoked_at, UTC_TIMESTAMP(6)),
                    revoked_reason = COALESCE(revoked_reason, :reason)
                WHERE id = :id
                """)
                .param("reason", reason)
                .param("id", id)
                .update();
    }

    int revokeFamily(String familyId, String reason) {
        return db.sql("""
                UPDATE refresh_tokens
                SET revoked_at = UTC_TIMESTAMP(6), revoked_reason = :reason
                WHERE family_id = :familyId AND revoked_at IS NULL
                """)
                .param("reason", reason)
                .param("familyId", familyId)
                .update();
    }

    int revokeAllUserRefreshTokens(long userId, String reason) {
        return db.sql("""
                UPDATE refresh_tokens
                SET revoked_at = UTC_TIMESTAMP(6), revoked_reason = :reason
                WHERE user_id = :userId AND revoked_at IS NULL
                """)
                .param("reason", reason)
                .param("userId", userId)
                .update();
    }

    private static Timestamp utc(Instant instant) {
        return Timestamp.from(instant.truncatedTo(ChronoUnit.MICROS));
    }

    private static Instant toInstant(LocalDateTime dt) {
        return dt == null ? null : dt.toInstant(ZoneOffset.UTC);
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        String trimmed = value.strip();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }
}
