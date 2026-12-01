import { useState, type FormEvent } from 'react';
import { createRoot } from 'react-dom/client';
import { ArrowRight, Box, LogOut, Repeat2, Warehouse as WarehouseIcon } from 'lucide-react';
import { BrowserRouter, Link, Navigate, NavLink, Route, Routes } from 'react-router-dom';
import WarehouseOverview from './warehouse/Overview';
import WarehouseDetails from './warehouse/Details';
import WarehouseForm, { EditWarehouse } from './warehouse/WarehouseForm';
import TransferList from './transfers/TransferList';
import TransferForm from './transfers/TransferForm';
import TransferDetails from './transfers/TransferDetails';
import { AccessContext, type Overview, request, useResource, warehouseApi } from './warehouse/api';
import { Feedback, Loading } from './warehouse/ui';
import './styles.css';

const overviewPath = warehouseApi + '/overview';

function Brand() {
  return <span className="brand"><span className="brand-mark"><Box size={19} aria-hidden="true" /></span>
    <span>Soledify <small>Systems</small></span></span>;
}

function App() {
  const [session, setSession] = useState<{ token: string; overview: Overview }>();
  if (!session) return <SignIn onSignIn={(token, overview) => setSession({ token, overview })} />;

  return <AccessContext.Provider value={session.token}>
    <a className="skip-link" href="#content">Skip to main content</a>
    <header className="topbar">
      <Link to="/warehouses" aria-label="Soledify Systems warehouse overview"><Brand /></Link>
      <div className="topbar-end">{session.overview.developmentData && <span className="sample-label">Development data</span>}
        <button className="button sign-out" type="button" onClick={() => setSession(undefined)}><LogOut size={16} aria-hidden="true" />Sign out</button>
      </div>
    </header>
    <div className="layout">
      <aside className="sidebar"><nav aria-label="Main navigation">
        <NavLink to="/warehouses"><WarehouseIcon size={18} aria-hidden="true" />Warehouses</NavLink>
        <NavLink to="/transfers"><Repeat2 size={18} aria-hidden="true" />Transfers</NavLink>
      </nav></aside>
      <main id="content" className="content" tabIndex={-1}>
        <Routes>
          <Route path="/" element={<Navigate to="/warehouses" replace />} />
          <Route path="/warehouses" element={<Directory />} />
          <Route path="/warehouses/new" element={session.overview.canCreate ? <WarehouseForm />
            : <Feedback error={new Error('Your account cannot create warehouses.')} />} />
          <Route path="/warehouses/:id" element={<WarehouseDetails canManage={session.overview.canManage} />} />
          <Route path="/warehouses/:id/edit" element={<EditWarehouse canManage={session.overview.canManage} />} />
          <Route path="/transfers" element={<TransferList />} />
          <Route path="/transfers/new" element={<TransferForm />} />
          <Route path="/transfers/:id" element={<TransferDetails />} />
          <Route path="*" element={<><h1>Page not found</h1><Link className="cell-link" to="/warehouses">Go to warehouse overview</Link></>} />
        </Routes>
      </main>
    </div>
  </AccessContext.Provider>;
}

function Directory() {
  const overview = useResource<Overview>(overviewPath);
  if (overview.error) return <Feedback error={overview.error} retry={overview.reload} />;
  if (!overview.value) return <Loading>Loading warehouse overview…</Loading>;
  return <WarehouseOverview overview={overview.value} />;
}

function SignIn({ onSignIn }: { onSignIn: (token: string, overview: Overview) => void }) {
  const [error, setError] = useState<Error>();
  const [loading, setLoading] = useState(false);

  async function signIn(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const token = String(data.get('accessToken') ?? '').trim();
    setLoading(true);
    setError(undefined);
    try {
      const overview = await request<Overview>(overviewPath, token);
      onSignIn(token, overview);
    } catch (failure) {
      setError(failure as Error);
    } finally {
      setLoading(false);
    }
  }

  return <main className="sign-in">
    <section className="panel sign-in-panel" aria-labelledby="access-title">
      <Brand />
      <h1 id="access-title">Warehouse access</h1>
      <p>Enter your warehouse access token to open the inventory workspace.</p>
      <form onSubmit={signIn}>
        <label className="field"><span>Access token</span>
          <input type="password" name="accessToken" required autoComplete="off" spellCheck={false} />
        </label>
        {error && <Feedback error={error} />}
        <button className="button primary" disabled={loading}>{loading ? 'Checking access…' : 'Open workspace'}<ArrowRight size={17} aria-hidden="true" /></button>
      </form>
    </section>
  </main>;
}

createRoot(document.getElementById('root')!).render(<BrowserRouter><App /></BrowserRouter>);
