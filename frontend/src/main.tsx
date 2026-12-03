import { useState, type FormEvent } from 'react';
import { createRoot } from 'react-dom/client';
import { ArrowRight, ChartNoAxesCombined, BriefcaseBusiness, Box, LogOut, Repeat2, Warehouse as WarehouseIcon } from 'lucide-react';
import { BrowserRouter, Link, Navigate, NavLink, Route, Routes } from 'react-router-dom';
import WarehouseOverview from './warehouse/Overview';
import WarehouseDetails from './warehouse/Details';
import WarehouseForm, { EditWarehouse } from './warehouse/WarehouseForm';
import TransferList from './transfers/TransferList';
import TransferForm from './transfers/TransferForm';
import TransferDetails from './transfers/TransferDetails';
import { AccessContext, type Overview, request, useResource, warehouseApi } from './warehouse/api';
import { Feedback, Loading } from './warehouse/ui';
import { ProjectAllocations, ProjectDispatches } from './projects/ProjectMaterials';
import ProjectRecommendations from './projects/ProjectRecommendations';
import Insights from './projects/Insights';
import ProjectReadiness from './projects/ProjectReadiness';
import ProjectReservations from './projects/ProjectReservations';
import ProjectBom from './projects/ProjectBom';
import { ProjectDirectory, ProjectRoute } from './projects/Projects';
import './styles.css';

type Session = { warehouses: boolean; projects: boolean; canCreate: boolean; canManage: boolean; developmentData: boolean };

const overviewPath = warehouseApi + '/overview';

function Brand() {
  return <span className="brand"><span className="brand-mark"><Box size={19} aria-hidden="true" /></span>
    <span>Soledify <small>Systems</small></span></span>;
}

function App() {
  const [session, setSession] = useState<{ token: string; overview: Session }>();
  if (!session) return <SignIn onSignIn={(token, overview) => setSession({ token, overview })} />;

  const home = session.overview.warehouses ? '/warehouses' : '/projects';
  return <AccessContext.Provider value={session.token}>
    <a className="skip-link" href="#content">Skip to main content</a>
    <header className="topbar">
      <Link to={home} aria-label="Soledify Systems workspace"><Brand /></Link>
      <div className="topbar-end">{session.overview.developmentData && <span className="sample-label">Development data</span>}
        <button className="button sign-out" type="button" onClick={() => setSession(undefined)}><LogOut size={16} aria-hidden="true" />Sign out</button>
      </div>
    </header>
    <div className="layout">
      <aside className="sidebar"><nav aria-label="Main navigation">
        {session.overview.warehouses && <NavLink to="/warehouses"><WarehouseIcon size={18} aria-hidden="true" />Warehouses</NavLink>}
        {session.overview.warehouses && <NavLink to="/transfers"><Repeat2 size={18} aria-hidden="true" />Transfers</NavLink>}
        <NavLink to="/insights"><ChartNoAxesCombined size={18} aria-hidden="true" />Insights</NavLink>
        {session.overview.projects && <NavLink to="/projects"><BriefcaseBusiness size={18} aria-hidden="true" />Projects</NavLink>}
      </nav></aside>
      <main id="content" className="content" tabIndex={-1}>
        <Routes>
          <Route path="/" element={<Navigate to={home} replace />} />
          <Route path="/warehouses" element={<Directory />} />
          <Route path="/warehouses/new" element={session.overview.canCreate ? <WarehouseForm />
            : <Feedback error={new Error('Your account cannot create warehouses.')} />} />
          <Route path="/warehouses/:id" element={<WarehouseDetails canManage={session.overview.canManage} />} />
          <Route path="/warehouses/:id/edit" element={<EditWarehouse canManage={session.overview.canManage} />} />
          <Route path="/transfers" element={<TransferList />} />
          <Route path="/transfers/new" element={<TransferForm />} />
          <Route path="/transfers/:id" element={<TransferDetails />} />
          <Route path="/insights" element={<Insights />} />
          <Route path="/projects" element={<ProjectDirectory />} />
          <Route path="/projects/new" element={<ProjectRoute key="create" mode="create" />} />
          <Route path="/projects/:id" element={<ProjectRoute key="detail" mode="detail" />} />
          <Route path="/projects/:id/allocations" element={<ProjectAllocations />} />
          <Route path="/projects/:id/dispatches" element={<ProjectDispatches />} />
          <Route path="/projects/:id/reservations" element={<ProjectReservations />} />
          <Route path="/projects/:id/readiness" element={<ProjectReadiness />} />
          <Route path="/projects/:id/bom/:lineId/recommendations" element={<ProjectRecommendations />} />
          <Route path="/projects/:id/bom" element={<ProjectBom />} />
          <Route path="/projects/:id/edit" element={<ProjectRoute key="edit" mode="edit" />} />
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

function SignIn({ onSignIn }: { onSignIn: (token: string, overview: Session) => void }) {
  const [error, setError] = useState<Error>();
  const [loading, setLoading] = useState(false);

  async function signIn(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const token = String(data.get('accessToken') ?? '').trim();
    setLoading(true);
    setError(undefined);
    try {
      const overview = await request<Session>('/api/workspace', token);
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
      <h1 id="access-title">Workspace access</h1>
      <p>Enter your access token to open the inventory workspace.</p>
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
