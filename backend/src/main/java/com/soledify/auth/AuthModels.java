package com.soledify.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

/**
 * Request and response DTOs for authentication, user management, and DB-backed RBAC APIs.
 */
public final class AuthModels {
    private AuthModels() {}

    public record Page<T>(List<T> items, long total, int page, int size) {}

    public record LoginRequest(
            @NotBlank @Size(max = 160) String identifier,
            @NotBlank @Size(max = 128) String password) {}

    public record LogoutRequest(boolean allSessions) {}

    public record ChangePasswordRequest(
            @NotBlank @Size(max = 128) String currentPassword,
            @NotBlank @Size(min = 8, max = 128) String newPassword) {}

    public record UserProfile(
            Long id,
            String subject,
            String username,
            String email,
            String displayName,
            boolean active,
            boolean mustChangePassword,
            List<String> roles,
            List<String> permissions,
            List<Long> warehouseIds,
            List<Long> projectIds,
            String source) {}

    public record AuthResponse(
            String accessToken,
            String tokenType,
            long expiresIn,
            UserProfile user) {}

    public record DirectoryUser(long id, String subject, String displayName) {}

    public record RoleSummary(
            long id,
            String code,
            String name,
            String description,
            boolean systemRole,
            boolean active,
            long version,
            Instant updatedAt) {}

    public record RoleDetail(
            long id,
            String code,
            String name,
            String description,
            boolean systemRole,
            boolean active,
            long version,
            Instant createdAt,
            Instant updatedAt,
            List<String> permissionCodes) {}

    public record PermissionItem(
            long id,
            String code,
            String name,
            String description,
            String module) {}

    public record UserSummary(
            long id,
            String subject,
            String username,
            String email,
            String displayName,
            boolean active,
            boolean mustChangePassword,
            long version,
            Instant lastLoginAt,
            List<String> roles,
            List<Long> warehouseIds,
            List<Long> projectIds) {}

    public record UserDetail(
            long id,
            String subject,
            String username,
            String email,
            String displayName,
            boolean active,
            boolean mustChangePassword,
            long tokenVersion,
            long version,
            Instant lastLoginAt,
            Instant disabledAt,
            String disabledBy,
            String createdBy,
            Instant createdAt,
            Instant updatedAt,
            List<RoleSummary> roles,
            List<String> permissions,
            List<Long> warehouseIds,
            List<Long> projectIds) {}

    public record CreateUserRequest(
            @NotBlank @Pattern(regexp = "[a-zA-Z0-9][a-zA-Z0-9._-]{1,79}") String username,
            @NotBlank @Email @Size(max = 160) String email,
            @NotBlank @Size(max = 120) String displayName,
            @NotBlank @Size(min = 8, max = 128) String initialPassword,
            Boolean mustChangePassword,
            List<@Positive Long> roleIds,
            List<@Positive Long> warehouseIds,
            List<@Positive Long> projectIds) {}

    public record UpdateUserRequest(
            @NotBlank @Size(max = 120) String displayName,
            @NotBlank @Email @Size(max = 160) String email,
            @NotNull @PositiveOrZero Long version) {}

    public record VersionRequest(@NotNull @PositiveOrZero Long version) {}

    public record AssignRolesRequest(
            @NotNull List<@Positive Long> roleIds,
            @NotNull @PositiveOrZero Long version) {}

    public record AssignScopesRequest(
            @NotNull List<@Positive Long> warehouseIds,
            @NotNull List<@Positive Long> projectIds,
            @NotNull @PositiveOrZero Long version) {}

    public record ResetPasswordRequest(
            @NotBlank @Size(min = 8, max = 128) String temporaryPassword,
            boolean mustChangePassword,
            @NotNull @PositiveOrZero Long version) {}

    public record CreateRoleRequest(
            @NotBlank @Pattern(regexp = "[A-Z][A-Z0-9_]{1,63}") String code,
            @NotBlank @Size(max = 120) String name,
            @Size(max = 500) String description,
            @NotNull List<@NotBlank @Size(max = 80) String> permissionCodes) {}

    public record UpdateRoleRequest(
            @NotBlank @Size(max = 120) String name,
            @Size(max = 500) String description,
            boolean active,
            @NotNull List<@NotBlank @Size(max = 80) String> permissionCodes,
            @NotNull @PositiveOrZero Long version) {}
}
