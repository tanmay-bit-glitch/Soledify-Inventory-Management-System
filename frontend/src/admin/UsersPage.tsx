import { useContext, useState, type FormEvent } from 'react';
import { KeyRound, Plus, Shield, UserCheck, UserPlus, UserX, Users } from 'lucide-react';
import { useAuth, type RoleSummary, type UserDetail, type UserSummary } from '../auth/api';
import { AccessContext, ApiError, type Page, queryPath, request, timestamp, useResource } from '../warehouse/api';
import { Empty, Feedback, Loading, PageHeading, Pagination, SearchField, Status, Table } from '../warehouse/ui';

function parseIdList(raw: string): number[] | null {
  const trimmed = raw.trim();
  if (!trimmed) return [];
  const parts = trimmed.split(',').map((s) => s.trim()).filter(Boolean);
  const ids: number[] = [];
  for (const part of parts) {
    if (!/^\d+$/.test(part)) return null;
    const num = Number(part);
    if (!Number.isSafeInteger(num) || num <= 0) return null;
    ids.push(num);
  }
  return Array.from(new Set(ids));
}

export default function UsersPage() {
  const token = useContext(AccessContext);
  const { profile, hasPermission, hasAnyPermission } = useAuth();
  const canRead = hasAnyPermission('users.read', 'users.manage');
  const canManage = hasPermission('users.manage');

  const [search, setSearch] = useState('');
  const [activeFilter, setActiveFilter] = useState('');
  const [roleFilter, setRoleFilter] = useState('');
  const [page, setPage] = useState(0);
  const [creating, setCreating] = useState(false);
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [banner, setBanner] = useState<string>();

  const users = useResource<Page<UserSummary>>(
    canRead ? queryPath('/api/users', { search, active: activeFilter, role: roleFilter, page, size: 10 }) : null,
  );
  const roles = useResource<Page<RoleSummary>>(canRead ? '/api/roles?size=100' : null);

  if (!canRead) {
    return <Feedback error={new Error('You do not have permission to view user administration.')} />;
  }

  return (
    <>
      <PageHeading
        title="Users & access"
        description="Manage accounts, role bundles, and row-level warehouse/project scopes."
        action={
          canManage && (
            <button
              type="button"
              className="button primary"
              onClick={() => {
                setCreating((v) => !v);
                setSelectedId(null);
              }}
            >
              <Plus size={18} aria-hidden="true" />
              {creating ? 'Close form' : 'Create user'}
            </button>
          )
        }
      />

      {banner && (
        <div className="feedback success" role="status">
          <span>{banner}</span>
        </div>
      )}

      {creating && canManage && roles.value && (
        <CreateUserPanel
          roles={roles.value.items.filter((r) => r.active)}
          onCreated={(user) => {
            setCreating(false);
            setSelectedId(user.id);
            setBanner(`Created account ${user.username}.`);
            users.reload();
          }}
          onCancel={() => setCreating(false)}
        />
      )}

      {selectedId !== null && roles.value && (
        <UserDetailPanel
          key={selectedId}
          userId={selectedId}
          canManage={canManage}
          currentSubject={profile?.subject ?? ''}
          availableRoles={roles.value.items.filter((r) => r.active)}
          onUpdated={(message) => {
            setBanner(message);
            users.reload();
          }}
          onClose={() => setSelectedId(null)}
        />
      )}

      <section className="panel" aria-labelledby="users-directory-title">
        <div className="panel-header">
          <div className="panel-title">
            <Users size={19} aria-hidden="true" />
            <h2 id="users-directory-title">User directory</h2>
          </div>
          <div className="filters">
            <SearchField
              label="Search users"
              value={search}
              onChange={(v) => {
                setSearch(v);
                setPage(0);
              }}
            />
            <select
              aria-label="Account status"
              value={activeFilter}
              onChange={(e) => {
                setActiveFilter(e.target.value);
                setPage(0);
              }}
            >
              <option value="">All statuses</option>
              <option value="true">Active</option>
              <option value="false">Disabled</option>
            </select>
            <select
              aria-label="Filter by role"
              value={roleFilter}
              onChange={(e) => {
                setRoleFilter(e.target.value);
                setPage(0);
              }}
            >
              <option value="">All roles</option>
              {roles.value?.items.map((role) => (
                <option key={role.id} value={role.code}>
                  {role.name}
                </option>
              ))}
            </select>
          </div>
        </div>

        {users.loading && <Loading>Loading users…</Loading>}
        {users.error && <Feedback error={users.error} retry={users.reload} />}
        {users.value && (
          <>
            {users.value.items.length ? (
              <Table label="Users" headers={['User', 'Email', 'Roles', 'Scopes', 'Status', 'Action']}>
                {users.value.items.map((u) => (
                  <tr key={u.id}>
                    <td>
                      <strong>{u.displayName}</strong>
                      <small>{u.username}</small>
                    </td>
                    <td>{u.email}</td>
                    <td>{u.roles.length ? u.roles.join(', ') : <span className="muted">None</span>}</td>
                    <td>
                      <small>
                        WH: {u.warehouseIds.length} · PRJ: {u.projectIds.length}
                      </small>
                    </td>
                    <td>
                      <Status active={u.active} />
                    </td>
                    <td>
                      <button
                        type="button"
                        className="button"
                        onClick={() => {
                          setCreating(false);
                          setSelectedId(u.id);
                        }}
                      >
                        {canManage ? 'Manage' : 'Inspect'}
                      </button>
                    </td>
                  </tr>
                ))}
              </Table>
            ) : (
              <Empty>No users match these filters.</Empty>
            )}
            <Pagination data={users.value} onPage={setPage} />
          </>
        )}
      </section>
      {void token}
    </>
  );
}

function CreateUserPanel({
  roles,
  onCreated,
  onCancel,
}: {
  roles: RoleSummary[];
  onCreated: (user: UserDetail) => void;
  onCancel: () => void;
}) {
  const token = useContext(AccessContext);
  const [username, setUsername] = useState('');
  const [email, setEmail] = useState('');
  const [displayName, setDisplayName] = useState('');
  const [initialPassword, setInitialPassword] = useState('');
  const [mustChangePassword, setMustChangePassword] = useState(true);
  const [selectedRoles, setSelectedRoles] = useState<number[]>([]);
  const [warehouseText, setWarehouseText] = useState('');
  const [projectText, setProjectText] = useState('');
  const [error, setError] = useState<Error>();
  const [saving, setSaving] = useState(false);

  const fieldErrors = error instanceof ApiError ? error.fields : {};

  function toggleRole(id: number) {
    setSelectedRoles((curr) => (curr.includes(id) ? curr.filter((r) => r !== id) : [...curr, id]));
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const warehouseIds = parseIdList(warehouseText);
    const projectIds = parseIdList(projectText);
    if (warehouseIds === null || projectIds === null) {
      setError(new Error('Warehouse and project scope IDs must be comma-separated positive integers.'));
      return;
    }
    setError(undefined);
    setSaving(true);
    try {
      const created = await request<UserDetail>('/api/users', token, {
        method: 'POST',
        body: JSON.stringify({
          username: username.trim(),
          email: email.trim(),
          displayName: displayName.trim(),
          initialPassword,
          mustChangePassword,
          roleIds: selectedRoles,
          warehouseIds,
          projectIds,
        }),
      });
      onCreated(created);
    } catch (failure) {
      setError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  return (
    <section className="panel form-panel" aria-labelledby="create-user-heading">
      <div className="panel-header">
        <div className="panel-title">
          <UserPlus size={18} aria-hidden="true" />
          <h2 id="create-user-heading">Create user</h2>
        </div>
      </div>
      {error && <Feedback error={error} />}
      <form className="form-layout" onSubmit={submit}>
        <div className="form-grid">
          <label className="field">
            <span>Username *</span>
            <input
              value={username}
              onChange={(e) => setUsername(e.target.value)}
              required
              pattern="[a-zA-Z0-9][a-zA-Z0-9._-]{1,79}"
              maxLength={80}
            />
            {fieldErrors.username && <small className="field-error">{fieldErrors.username}</small>}
          </label>
          <label className="field">
            <span>Email *</span>
            <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required maxLength={160} />
            {fieldErrors.email && <small className="field-error">{fieldErrors.email}</small>}
          </label>
          <label className="field">
            <span>Display name *</span>
            <input value={displayName} onChange={(e) => setDisplayName(e.target.value)} required maxLength={120} />
            {fieldErrors.displayName && <small className="field-error">{fieldErrors.displayName}</small>}
          </label>
          <label className="field">
            <span>Initial password (min 8 chars) *</span>
            <input
              type="password"
              value={initialPassword}
              onChange={(e) => setInitialPassword(e.target.value)}
              required
              minLength={8}
              maxLength={128}
              autoComplete="new-password"
            />
            {fieldErrors.initialPassword && <small className="field-error">{fieldErrors.initialPassword}</small>}
          </label>
          <label className="field">
            <span>Warehouse scope IDs (comma-separated)</span>
            <input placeholder="e.g. 1, 2" value={warehouseText} onChange={(e) => setWarehouseText(e.target.value)} />
          </label>
          <label className="field">
            <span>Project scope IDs (comma-separated)</span>
            <input placeholder="e.g. 1" value={projectText} onChange={(e) => setProjectText(e.target.value)} />
          </label>
          <label className="checkbox field full">
            <input
              type="checkbox"
              checked={mustChangePassword}
              onChange={(e) => setMustChangePassword(e.target.checked)}
            />
            Require password change after first sign in
          </label>
        </div>

        <fieldset className="form-panel">
          <legend>Assign roles</legend>
          <div className="role-checks">
            {roles.map((r) => (
              <label key={r.id} className="checkbox">
                <input type="checkbox" checked={selectedRoles.includes(r.id)} onChange={() => toggleRole(r.id)} />
                <span>
                  {r.name} <small>({r.code})</small>
                </span>
              </label>
            ))}
          </div>
        </fieldset>

        <div className="actions end">
          <button type="button" className="button" onClick={onCancel}>
            Cancel
          </button>
          <button type="submit" className="button primary" disabled={saving}>
            {saving ? 'Creating…' : 'Create account'}
          </button>
        </div>
      </form>
    </section>
  );
}

function UserDetailPanel({
  userId,
  canManage,
  currentSubject,
  availableRoles,
  onUpdated,
  onClose,
}: {
  userId: number;
  canManage: boolean;
  currentSubject: string;
  availableRoles: RoleSummary[];
  onUpdated: (message: string) => void;
  onClose: () => void;
}) {
  const token = useContext(AccessContext);
  const detail = useResource<UserDetail>('/api/users/' + userId);
  const [displayName, setDisplayName] = useState<string>();
  const [email, setEmail] = useState<string>();
  const [roleIds, setRoleIds] = useState<number[]>();
  const [warehouseText, setWarehouseText] = useState<string>();
  const [projectText, setProjectText] = useState<string>();
  const [tempPassword, setTempPassword] = useState('');
  const [mustChange, setMustChange] = useState(true);
  const [error, setError] = useState<Error>();
  const [busy, setBusy] = useState(false);

  if (detail.loading && !detail.value) return <Loading>Loading user details…</Loading>;
  if (detail.error) return <Feedback error={detail.error} retry={detail.reload} />;
  if (!detail.value) return null;

  const user = detail.value;
  const activeDisplayName = displayName ?? user.displayName;
  const activeEmail = email ?? user.email;
  const activeRoleIds = roleIds ?? user.roles.map((r) => r.id);
  const activeWarehouseText = warehouseText ?? user.warehouseIds.join(', ');
  const activeProjectText = projectText ?? user.projectIds.join(', ');
  const isSelf = user.subject === currentSubject;

  async function runAction(action: () => Promise<void>, message: string) {
    setError(undefined);
    setBusy(true);
    try {
      await action();
      setDisplayName(undefined);
      setEmail(undefined);
      setRoleIds(undefined);
      setWarehouseText(undefined);
      setProjectText(undefined);
      setTempPassword('');
      detail.reload();
      onUpdated(message);
    } catch (failure) {
      setError(failure as Error);
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="panel info-panel" aria-labelledby="manage-user-heading">
      <div className="panel-header">
        <div className="panel-title">
          <Shield size={19} aria-hidden="true" />
          <h2 id="manage-user-heading">
            {user.displayName} ({user.username})
          </h2>
          <Status active={user.active} />
        </div>
        <div className="actions">
          {canManage &&
            (user.active ? (
              <button
                type="button"
                className="button danger"
                disabled={busy || isSelf}
                title={isSelf ? 'You cannot disable your own account.' : undefined}
                onClick={() =>
                  runAction(async () => {
                    await request(`/api/users/${user.id}/disable`, token, {
                      method: 'POST',
                      body: JSON.stringify({ version: user.version }),
                    });
                  }, `Disabled user ${user.username} and revoked active tokens.`)
                }
              >
                <UserX size={16} aria-hidden="true" />
                Disable user
              </button>
            ) : (
              <button
                type="button"
                className="button"
                disabled={busy}
                onClick={() =>
                  runAction(async () => {
                    await request(`/api/users/${user.id}/enable`, token, {
                      method: 'POST',
                      body: JSON.stringify({ version: user.version }),
                    });
                  }, `Enabled user ${user.username}.`)
                }
              >
                <UserCheck size={16} aria-hidden="true" />
                Enable user
              </button>
            ))}
          <button type="button" className="button" onClick={onClose}>
            Close
          </button>
        </div>
      </div>

      {error && <Feedback error={error} />}

      <dl className="site-fields">
        <div>
          <dt>Subject</dt>
          <dd>{user.subject}</dd>
        </div>
        <div>
          <dt>Token version</dt>
          <dd>{user.tokenVersion}</dd>
        </div>
        <div>
          <dt>Last login</dt>
          <dd>{user.lastLoginAt ? timestamp(user.lastLoginAt) : 'Never'}</dd>
        </div>
        <div>
          <dt>Effective permissions ({user.permissions.length})</dt>
          <dd>{user.permissions.length ? user.permissions.join(', ') : 'None'}</dd>
        </div>
      </dl>

      {canManage && (
        <div className="admin-sections">
          <form
            className="form-layout"
            onSubmit={(e) => {
              e.preventDefault();
              runAction(async () => {
                await request(`/api/users/${user.id}`, token, {
                  method: 'PUT',
                  body: JSON.stringify({
                    displayName: activeDisplayName.trim(),
                    email: activeEmail.trim(),
                    version: user.version,
                  }),
                });
              }, `Saved profile details for ${user.username}.`);
            }}
          >
            <div className="form-grid">
              <label className="field">
                <span>Display name *</span>
                <input
                  value={activeDisplayName}
                  onChange={(e) => setDisplayName(e.target.value)}
                  required
                  maxLength={120}
                />
              </label>
              <label className="field">
                <span>Email *</span>
                <input type="email" value={activeEmail} onChange={(e) => setEmail(e.target.value)} required maxLength={160} />
              </label>
            </div>
            <div className="actions">
              <button type="submit" className="button primary" disabled={busy}>
                Save profile
              </button>
            </div>
          </form>

          <form
            className="form-layout"
            onSubmit={(e) => {
              e.preventDefault();
              runAction(async () => {
                await request(`/api/users/${user.id}/roles`, token, {
                  method: 'PUT',
                  body: JSON.stringify({ roleIds: activeRoleIds, version: user.version }),
                });
              }, `Updated roles for ${user.username}. Active access tokens invalidated.`);
            }}
          >
            <fieldset className="form-panel">
              <legend>Roles</legend>
              <div className="role-checks">
                {availableRoles.map((r) => (
                  <label key={r.id} className="checkbox">
                    <input
                      type="checkbox"
                      checked={activeRoleIds.includes(r.id)}
                      onChange={() =>
                        setRoleIds((curr) => {
                          const base = curr ?? activeRoleIds;
                          return base.includes(r.id) ? base.filter((id) => id !== r.id) : [...base, r.id];
                        })
                      }
                    />
                    <span>
                      {r.name} <small>({r.code})</small>
                    </span>
                  </label>
                ))}
              </div>
            </fieldset>
            <div className="actions">
              <button type="submit" className="button primary" disabled={busy}>
                Update roles
              </button>
            </div>
          </form>

          <form
            className="form-layout"
            onSubmit={(e) => {
              e.preventDefault();
              const warehouseIds = parseIdList(activeWarehouseText);
              const projectIds = parseIdList(activeProjectText);
              if (warehouseIds === null || projectIds === null) {
                setError(new Error('Warehouse and project scope IDs must be comma-separated positive integers.'));
                return;
              }
              runAction(async () => {
                await request(`/api/users/${user.id}/scopes`, token, {
                  method: 'PUT',
                  body: JSON.stringify({ warehouseIds, projectIds, version: user.version }),
                });
              }, `Updated warehouse/project scopes for ${user.username}.`);
            }}
          >
            <div className="form-grid">
              <label className="field">
                <span>Warehouse scope IDs</span>
                <input value={activeWarehouseText} onChange={(e) => setWarehouseText(e.target.value)} />
              </label>
              <label className="field">
                <span>Project scope IDs</span>
                <input value={activeProjectText} onChange={(e) => setProjectText(e.target.value)} />
              </label>
            </div>
            <div className="actions">
              <button type="submit" className="button primary" disabled={busy}>
                Update scopes
              </button>
            </div>
          </form>

          <form
            className="form-layout"
            onSubmit={(e) => {
              e.preventDefault();
              runAction(async () => {
                await request(`/api/users/${user.id}/reset-password`, token, {
                  method: 'POST',
                  body: JSON.stringify({
                    temporaryPassword: tempPassword,
                    mustChangePassword: mustChange,
                    version: user.version,
                  }),
                });
              }, `Reset password and revoked sessions for ${user.username}.`);
            }}
          >
            <div className="form-grid">
              <label className="field">
                <span>Temporary password (min 8 chars) *</span>
                <input
                  type="password"
                  value={tempPassword}
                  onChange={(e) => setTempPassword(e.target.value)}
                  required
                  minLength={8}
                  maxLength={128}
                  autoComplete="new-password"
                />
              </label>
              <label className="checkbox field">
                <input type="checkbox" checked={mustChange} onChange={(e) => setMustChange(e.target.checked)} />
                Force password change on login
              </label>
            </div>
            <div className="actions">
              <button type="submit" className="button" disabled={busy}>
                <KeyRound size={15} aria-hidden="true" />
                Reset password
              </button>
            </div>
          </form>
        </div>
      )}
    </section>
  );
}
