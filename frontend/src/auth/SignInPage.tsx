import { useState, type FormEvent } from 'react';
import { ArrowRight, Box, KeyRound, Lock } from 'lucide-react';
import type { Session } from '../warehouse/api';
import { request } from '../warehouse/api';
import { Feedback } from '../warehouse/ui';
import { fetchMe, loginRequest, type UserProfile } from './api';

export function Brand() {
  return (
    <span className="brand">
      <span className="brand-mark">
        <Box size={19} aria-hidden="true" />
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
    <main className="sign-in">
      <section className="panel sign-in-panel" aria-labelledby="access-title">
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
          <label className="field">
            <span>Password</span>
            <input
              type="password"
              name="password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              required
              autoComplete="current-password"
              maxLength={128}
            />
          </label>
          {loginError && <Feedback error={loginError} />}
          <button className="button primary" type="submit" disabled={loginLoading}>
            <Lock size={16} aria-hidden="true" />
            {loginLoading ? 'Signing in…' : 'Sign in'}
          </button>
        </form>

        <div className="dev-token-box">
          <div className="dev-token-heading">
            <KeyRound size={15} aria-hidden="true" />
            <span>Development access token</span>
          </div>
          <p className="muted">Secondary option for local development and automated test tokens.</p>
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
