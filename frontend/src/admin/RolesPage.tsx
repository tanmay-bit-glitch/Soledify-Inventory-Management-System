import { useContext, useState, type FormEvent } from 'react';
import { LockKeyhole, Plus, ShieldAlert } from 'lucide-react';
import { useAuth, type PermissionItem, type RoleDetail, type RoleSummary } from '../auth/api';
import { AccessContext, ApiError, type Page, request, useResource } from '../warehouse/api';
import { Feedback, Loading, PageHeading, Status, Table } from '../warehouse/ui';

export default function RolesPage() {
  const { hasPermission, hasAnyPermission } = useAuth();
  const canRead = hasAnyPermission('users.read', 'users.manage', 'roles.manage');
  const canManage = hasPermission('roles.manage');

  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [creating, setCreating] = useState(false);
  const [banner, setBanner] = useState<string>();

  const roles = useResource<Page<RoleSummary>>(canRead ? '/api/roles?size=50' : null);
  const permissions = useResource<PermissionItem[]>(canRead ? '/api/permissions' : null);

  if (!canRead) {
    return <Feedback error={new Error('You do not have permission to view roles and permissions.')} />;
  }

  return (
    <>
      <PageHeading
        title="Roles & permissions"
        description="Inspect database-backed functional roles and configurable permission grants."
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
              {creating ? 'Close form' : 'New role'}
            </button>
          )
        }
      />

      {banner && (
        <div className="feedback success" role="status">
          <span>{banner}</span>
        </div>
      )}

      {creating && canManage && permissions.value && (
        <CreateRolePanel
          permissions={permissions.value}
          onCreated={(role) => {
            setCreating(false);
            setSelectedId(role.id);
            setBanner(`Created role ${role.code}.`);
            roles.reload();
          }}
          onCancel={() => setCreating(false)}
        />
      )}

      {selectedId !== null && permissions.value && (
        <RoleDetailPanel
          key={selectedId}
          roleId={selectedId}
          canManage={canManage}
          allPermissions={permissions.value}
          onUpdated={(msg) => {
            setBanner(msg);
            roles.reload();
          }}
          onClose={() => setSelectedId(null)}
        />
      )}

      <section className="panel" aria-labelledby="roles-list-title">
        <div className="panel-header">
          <div className="panel-title">
            <LockKeyhole size={19} aria-hidden="true" />
            <h2 id="roles-list-title">Configured roles</h2>
          </div>
        </div>

        {roles.loading && <Loading>Loading roles…</Loading>}
        {roles.error && <Feedback error={roles.error} retry={roles.reload} />}
        {roles.value && (
          <Table label="Roles" headers={['Role', 'Code', 'Description', 'System', 'Status', 'Action']}>
            {roles.value.items.map((role) => (
              <tr key={role.id}>
                <td>
                  <strong>{role.name}</strong>
                </td>
                <td>{role.code}</td>
                <td>{role.description ?? '—'}</td>
                <td>{role.systemRole ? 'Built-in' : 'Custom'}</td>
                <td>
                  <Status active={role.active} />
                </td>
                <td>
                  <button
                    type="button"
                    className="button"
                    onClick={() => {
                      setCreating(false);
                      setSelectedId(role.id);
                    }}
                  >
                    {canManage ? 'Configure' : 'View permissions'}
                  </button>
                </td>
              </tr>
            ))}
          </Table>
        )}
      </section>
    </>
  );
}

function CreateRolePanel({
  permissions,
  onCreated,
  onCancel,
}: {
  permissions: PermissionItem[];
  onCreated: (role: RoleDetail) => void;
  onCancel: () => void;
}) {
  const token = useContext(AccessContext);
  const [code, setCode] = useState('');
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [selectedCodes, setSelectedCodes] = useState<string[]>([]);
  const [error, setError] = useState<Error>();
  const [saving, setSaving] = useState(false);

  const fieldErrors = error instanceof ApiError ? error.fields : {};

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(undefined);
    setSaving(true);
    try {
      const created = await request<RoleDetail>('/api/roles', token, {
        method: 'POST',
        body: JSON.stringify({
          code: code.trim(),
          name: name.trim(),
          description: description.trim() || null,
          permissionCodes: selectedCodes,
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
    <section className="panel form-panel" aria-labelledby="create-role-heading">
      <div className="panel-header">
        <div className="panel-title">
          <ShieldAlert size={18} aria-hidden="true" />
          <h2 id="create-role-heading">Create custom role</h2>
        </div>
      </div>
      {error && <Feedback error={error} />}
      <form className="form-layout" onSubmit={submit}>
        <div className="form-grid">
          <label className="field">
            <span>Role code (UPPER_SNAKE_CASE) *</span>
            <input value={code} onChange={(e) => setCode(e.target.value)} required pattern="[A-Z][A-Z0-9_]{1,63}" />
            {fieldErrors.code && <small className="field-error">{fieldErrors.code}</small>}
          </label>
          <label className="field">
            <span>Display name *</span>
            <input value={name} onChange={(e) => setName(e.target.value)} required maxLength={120} />
          </label>
          <label className="field full">
            <span>Description</span>
            <input value={description} onChange={(e) => setDescription(e.target.value)} maxLength={500} />
          </label>
        </div>

        <PermissionGrid
          allPermissions={permissions}
          selected={selectedCodes}
          readOnly={false}
          onToggle={(c) =>
            setSelectedCodes((curr) => (curr.includes(c) ? curr.filter((x) => x !== c) : [...curr, c]))
          }
        />

        <div className="actions end">
          <button type="button" className="button" onClick={onCancel}>
            Cancel
          </button>
          <button type="submit" className="button primary" disabled={saving}>
            {saving ? 'Creating…' : 'Create role'}
          </button>
        </div>
      </form>
    </section>
  );
}

function RoleDetailPanel({
  roleId,
  canManage,
  allPermissions,
  onUpdated,
  onClose,
}: {
  roleId: number;
  canManage: boolean;
  allPermissions: PermissionItem[];
  onUpdated: (msg: string) => void;
  onClose: () => void;
}) {
  const token = useContext(AccessContext);
  const detail = useResource<RoleDetail>('/api/roles/' + roleId);
  const [name, setName] = useState<string>();
  const [description, setDescription] = useState<string>();
  const [active, setActive] = useState<boolean>();
  const [selectedCodes, setSelectedCodes] = useState<string[]>();
  const [error, setError] = useState<Error>();
  const [saving, setSaving] = useState(false);

  if (detail.loading && !detail.value) return <Loading>Loading role…</Loading>;
  if (detail.error) return <Feedback error={detail.error} retry={detail.reload} />;
  if (!detail.value) return null;

  const role = detail.value;
  const activeName = name ?? role.name;
  const activeDescription = description ?? (role.description ?? '');
  const activeState = active ?? role.active;
  const activeCodes = selectedCodes ?? role.permissionCodes;

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(undefined);
    setSaving(true);
    try {
      await request<RoleDetail>('/api/roles/' + role.id, token, {
        method: 'PUT',
        body: JSON.stringify({
          name: activeName.trim(),
          description: activeDescription.trim() || null,
          active: activeState,
          permissionCodes: activeCodes,
          version: role.version,
        }),
      });
      setName(undefined);
      setDescription(undefined);
      setActive(undefined);
      setSelectedCodes(undefined);
      detail.reload();
      onUpdated(`Updated role ${role.code} permissions and invalidated affected user tokens.`);
    } catch (failure) {
      setError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  return (
    <section className="panel info-panel" aria-labelledby="role-detail-heading">
      <div className="panel-header">
        <div className="panel-title">
          <LockKeyhole size={18} aria-hidden="true" />
          <h2 id="role-detail-heading">
            {role.name} ({role.code})
          </h2>
          <Status active={role.active} />
        </div>
        <button type="button" className="button" onClick={onClose}>
          Close
        </button>
      </div>

      {error && <Feedback error={error} />}

      <form className="form-layout" onSubmit={save}>
        {canManage && (
          <div className="form-grid">
            <label className="field">
              <span>Role name *</span>
              <input value={activeName} onChange={(e) => setName(e.target.value)} required maxLength={120} />
            </label>
            <label className="field">
              <span>Description</span>
              <input value={activeDescription} onChange={(e) => setDescription(e.target.value)} maxLength={500} />
            </label>
            <label className="checkbox field full">
              <input
                type="checkbox"
                checked={activeState}
                disabled={role.code === 'SUPER_ADMIN'}
                onChange={(e) => setActive(e.target.checked)}
              />
              Role active
            </label>
          </div>
        )}

        <PermissionGrid
          allPermissions={allPermissions}
          selected={activeCodes}
          readOnly={!canManage}
          onToggle={(c) =>
            setSelectedCodes((curr) => {
              const base = curr ?? activeCodes;
              return base.includes(c) ? base.filter((x) => x !== c) : [...base, c];
            })
          }
        />

        {canManage && (
          <div className="actions end">
            <button type="submit" className="button primary" disabled={saving}>
              {saving ? 'Saving…' : 'Save role permissions'}
            </button>
          </div>
        )}
      </form>
    </section>
  );
}

function PermissionGrid({
  allPermissions,
  selected,
  readOnly,
  onToggle,
}: {
  allPermissions: PermissionItem[];
  selected: string[];
  readOnly: boolean;
  onToggle: (code: string) => void;
}) {
  const modules = Array.from(new Set(allPermissions.map((p) => p.module)));
  if (!allPermissions.length) {
    return <p className="muted">No permissions seeded yet in this environment.</p>;
  }
  return (
    <div className="perm-groups">
      {modules.map((mod) => (
        <fieldset key={mod} className="form-panel">
          <legend>{mod}</legend>
          <div className="role-checks">
            {allPermissions
              .filter((p) => p.module === mod)
              .map((p) => (
                <label key={p.id} className="checkbox">
                  <input
                    type="checkbox"
                    disabled={readOnly}
                    checked={selected.includes(p.code)}
                    onChange={() => onToggle(p.code)}
                  />
                  <span>
                    {p.code} <small>· {p.name}</small>
                  </span>
                </label>
              ))}
          </div>
        </fieldset>
      ))}
    </div>
  );
}
