import { useState, type FormEvent } from 'react';
import { ArrowRight, Eye, EyeOff, KeyRound, Sun } from 'lucide-react';
import type { Session } from '../warehouse/api';
import { request } from '../warehouse/api';
import { Feedback } from '../warehouse/ui';
import { fetchMe, loginRequest, type UserProfile } from './api';

export function Brand() {
  return (
    <span className="brand">
      <span className="brand-mark">
        <Sun size={22} strokeWidth={1.8} aria-hidden="true" />
      </span>
      <span>
        Soledify <small>Systems</small>
      </span>
    </span>
  );
}

export default function SignInPage({
  onAuthenticated,
  initialMessage,
}: {
  onAuthenticated: (token: string, overview: Session, profile: UserProfile) => void;
  initialMessage?: string;
}) {
  const [identifier, setIdentifier] = useState('');
  const [password, setPassword] = useState('');
  const [passwordVisible, setPasswordVisible] = useState(false);
  const [loginError, setLoginError] = useState<Error>();
  const [loginLoading, setLoginLoading] = useState(false);

  const [tokenError, setTokenError] = useState<Error>();
  const [tokenLoading, setTokenLoading] = useState(false);

  async function handleCredentialLogin(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setLoginError(undefined);
    setLoginLoading(true);
    try {
      const auth = await loginRequest(identifier.trim(), password);
      const overview = await request<Session>('/api/workspace', auth.accessToken);
      onAuthenticated(auth.accessToken, overview, auth.user);
    } catch (failure) {
      setLoginError(failure as Error);
    } finally {
      setLoginLoading(false);
    }
  }

  async function handleDevTokenLogin(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const token = String(data.get('accessToken') ?? '').trim();
    setTokenLoading(true);
    setTokenError(undefined);
    try {
      const [overview, profile] = await Promise.all([
        request<Session>('/api/workspace', token),
        fetchMe(token),
      ]);
      onAuthenticated(token, overview, profile);
    } catch (failure) {
      setTokenError(failure as Error);
    } finally {
      setTokenLoading(false);
    }
  }

  return (
    <main className="sign-in sign-in-with-photo">
      <div className="sign-in-photo" aria-hidden="true" />
      <section className="sign-in-panel" aria-labelledby="access-title">
        <Brand />
        <h1 id="access-title">Workspace sign in</h1>
        <p>Sign in with your Soledify account to access inventory and project operations.</p>
        {initialMessage && <Feedback error={new Error(initialMessage)} />}
        <form onSubmit={handleCredentialLogin}>
          <label className="field">
            <span>Username or email</span>
            <input
              type="text"
              name="identifier"
              value={identifier}
              onChange={(e) => setIdentifier(e.target.value)}
              required
              autoComplete="username"
              maxLength={160}
            />
          </label>
          <div className="field">
            <label htmlFor="sign-in-password">Password</label>
            <div className="password-field">
              <input
                id="sign-in-password"
                type={passwordVisible ? 'text' : 'password'}
                name="password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                required
                autoComplete="current-password"
                maxLength={128}
              />
              <button
                className="button button-icon password-toggle"
                type="button"
                aria-label="Show characters"
                aria-pressed={passwordVisible}
                onClick={() => setPasswordVisible(!passwordVisible)}
              >
                {passwordVisible ? <EyeOff size={18} aria-hidden="true" /> : <Eye size={18} aria-hidden="true" />}
              </button>
            </div>
          </div>
          {loginError && <Feedback error={loginError} />}
          <button className="button primary" type="submit" disabled={loginLoading}>
            {loginLoading ? 'Signing in…' : 'Sign in'}
            <ArrowRight size={17} aria-hidden="true" />
          </button>
        </form>

        <div className="dev-token-box">
          <div className="dev-token-heading">
            <KeyRound size={15} aria-hidden="true" />
            <span>Development access token</span>
          </div>
          <p className="muted">Use a token for local development or test accounts.</p>
          <form onSubmit={handleDevTokenLogin}>
            <label className="field">
              <span>Access token</span>
              <input type="password" name="accessToken" required autoComplete="off" spellCheck={false} />
            </label>
            {tokenError && <Feedback error={tokenError} />}
            <button className="button" type="submit" disabled={tokenLoading}>
              {tokenLoading ? 'Checking access…' : 'Open workspace'}
              <ArrowRight size={17} aria-hidden="true" />
            </button>
          </form>
        </div>
      </section>
    </main>
  );
}
