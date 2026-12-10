import { useContext, useState, type FormEvent } from 'react';
import { KeyRound, ShieldCheck } from 'lucide-react';
import { AccessContext, ApiError, apiResponse } from '../warehouse/api';
import { Feedback, PageHeading } from '../warehouse/ui';
import { useAuth } from './api';

export default function AccountPage({ onPasswordChanged }: { onPasswordChanged: () => void }) {
  const token = useContext(AccessContext);
  const { profile } = useAuth();
  const [currentPassword, setCurrentPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [error, setError] = useState<Error>();
  const [saving, setSaving] = useState(false);
  const [success, setSuccess] = useState<string>();

  if (!profile) return null;

  const fieldErrors = error instanceof ApiError ? error.fields : {};

  async function handleChangePassword(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(undefined);
    setSuccess(undefined);
    if (newPassword !== confirmPassword) {
      setError(new Error('New password and confirmation do not match.'));
      return;
    }
    setSaving(true);
    try {
      await apiResponse('/api/auth/change-password', token, {
        method: 'POST',
        body: JSON.stringify({ currentPassword, newPassword }),
      });
      setCurrentPassword('');
      setNewPassword('');
      setConfirmPassword('');
      setSuccess('Password updated. Existing sessions were signed out; please sign in with your new password.');
      onPasswordChanged();
    } catch (failure) {
      setError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  return (
    <>
      <PageHeading
        title="Account & Access"
        description="Inspect your active identity, roles, permissions, and workspace scopes."
      />
      <section className="panel info-panel" aria-labelledby="account-profile">
        <div className="panel-title">
          <ShieldCheck size={19} aria-hidden="true" />
          <h2 id="account-profile">{profile.displayName}</h2>
        </div>
        <dl className="site-fields">
          <div>
            <dt>Subject</dt>
            <dd>{profile.subject}</dd>
          </div>
          <div>
            <dt>Username</dt>
            <dd>{profile.username}</dd>
          </div>
          {profile.email && (
            <div>
              <dt>Email</dt>
              <dd>{profile.email}</dd>
            </div>
          )}
          <div>
            <dt>Authentication source</dt>
            <dd>{profile.source}</dd>
          </div>
          <div>
            <dt>Roles</dt>
            <dd>{profile.roles.length ? profile.roles.join(', ') : 'None (token-direct)'}</dd>
          </div>
          <div>
            <dt>Warehouse scope IDs</dt>
            <dd>{profile.warehouseIds.length ? profile.warehouseIds.join(', ') : 'None / Global if permitted'}</dd>
          </div>
          <div>
            <dt>Project scope IDs</dt>
            <dd>{profile.projectIds.length ? profile.projectIds.join(', ') : 'None / Manager or global if permitted'}</dd>
          </div>
          <div>
            <dt>Permissions ({profile.permissions.length})</dt>
            <dd>{profile.permissions.length ? profile.permissions.join(', ') : 'No permissions granted'}</dd>
          </div>
        </dl>
      </section>

      {profile.source === 'local' && (
        <section className="panel form-panel" aria-labelledby="change-password-heading">
          <div className="panel-header">
            <div className="panel-title">
              <KeyRound size={18} aria-hidden="true" />
              <h2 id="change-password-heading">Change password</h2>
            </div>
          </div>
          {profile.mustChangePassword && (
            <div className="feedback feedback-error" role="status">
              <span>Your account requires a password update before continuing normal operations.</span>
            </div>
          )}
          {success && (
            <div className="feedback success" role="status">
              <span>{success}</span>
            </div>
          )}
          {error && <Feedback error={error} />}
          <form className="form-layout" onSubmit={handleChangePassword}>
            <div className="form-grid">
              <label className="field">
                <span>Current password *</span>
                <input
                  type="password"
                  value={currentPassword}
                  onChange={(e) => setCurrentPassword(e.target.value)}
                  required
                  autoComplete="current-password"
                />
                {fieldErrors.currentPassword && <small className="field-error">{fieldErrors.currentPassword}</small>}
              </label>
              <label className="field">
                <span>New password (min 8 chars) *</span>
                <input
                  type="password"
                  value={newPassword}
                  onChange={(e) => setNewPassword(e.target.value)}
                  required
                  minLength={8}
                  maxLength={128}
                  autoComplete="new-password"
                />
                {fieldErrors.newPassword && <small className="field-error">{fieldErrors.newPassword}</small>}
              </label>
              <label className="field">
                <span>Confirm new password *</span>
                <input
                  type="password"
                  value={confirmPassword}
                  onChange={(e) => setConfirmPassword(e.target.value)}
                  required
                  minLength={8}
                  maxLength={128}
                  autoComplete="new-password"
                />
              </label>
            </div>
            <div className="actions">
              <button className="button primary" type="submit" disabled={saving}>
                {saving ? 'Updating…' : 'Update password'}
              </button>
            </div>
          </form>
        </section>
      )}
    </>
  );
}
