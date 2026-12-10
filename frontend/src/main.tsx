import { useState, type FormEvent } from 'react';
import { createRoot } from 'react-dom/client';
import {
  ArrowRight,
  Award,
  BarChart3,
  BriefcaseBusiness,
  Box,
  Building2,
  ChartNoAxesCombined,
  ClipboardCheck,
  FileSpreadsheet,
  FileText,
  LogOut,
  PackageX,
  Repeat2,
  ShoppingCart,
  UserCheck,
  Users,
  Warehouse as WarehouseIcon,
} from 'lucide-react';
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
import Suppliers from './supplier/Suppliers';
import PurchaseOrders from './purchase-orders/PurchaseOrders';
import GoodsReceipts from './grn/GoodsReceipts';
import Customers from './customers/Customers';
import Quotations from './quotations/Quotations';
import SalesOrders from './sales-orders/SalesOrders';
import Performance from './performance/Performance';
import SalesInventoryAnalytics from './analytics/SalesInventoryAnalytics';
import SlowDeadStockReport from './reports/SlowDeadStockReport';
import SupplierPortal from './portals/SupplierPortal';
import CustomerPortal from './portals/CustomerPortal';
import './styles.css';

type Session = {
  warehouses: boolean;
  projects: boolean;
  suppliers: boolean;
  purchaseOrders: boolean;
  purchaseOrderRead: boolean;
  purchaseOrderManage: boolean;
  purchaseOrderApprove: boolean;
  grns: boolean;
  grnManage: boolean;
  customers: boolean;
  customerManage: boolean;
  quotations: boolean;
  quotationManage: boolean;
  salesOrders: boolean;
  salesOrderManage: boolean;
  analytics: boolean;
  analyticsManage: boolean;
  supplierPortal: boolean;
  customerPortal: boolean;
  supplierPortalId: number | null;
  customerPortalId: number | null;
  canCreate: boolean;
  canManage: boolean;
  developmentData: boolean;
};

const overviewPath = warehouseApi + '/overview';

function Brand() {
  return (
    <span className="brand">
      <span className="brand-mark"><Box size={19} aria-hidden="true" /></span>
      <span>Soledify <small>Systems</small></span>
    </span>
  );
}

function resolveHome(session: Session): string {
  if (session.warehouses) return '/warehouses';
  if (session.projects) return '/projects';
  if (session.suppliers) return '/suppliers';
  if (session.purchaseOrders) return '/purchase-orders';
  if (session.grns) return '/grns';
  if (session.customers) return '/customers';
  if (session.quotations) return '/quotations';
  if (session.salesOrders) return '/sales-orders';
  if (session.analytics) return '/analytics';
  if (session.supplierPortal) return '/portal/supplier';
  if (session.customerPortal) return '/portal/customer';
  return '/warehouses';
}

function App() {
  const [session, setSession] = useState<{ token: string; overview: Session }>();
  if (!session) return <SignIn onSignIn={(token, overview) => setSession({ token, overview })} />;

  const s = session.overview;
  const home = resolveHome(s);

  return (
    <AccessContext.Provider value={session.token}>
      <a className="skip-link" href="#content">Skip to main content</a>
      <header className="topbar">
        <Link to={home} aria-label="Soledify Systems workspace"><Brand /></Link>
        <div className="topbar-end">
          {s.developmentData && <span className="sample-label">Development data</span>}
          <button className="button sign-out" type="button" onClick={() => setSession(undefined)}>
            <LogOut size={16} aria-hidden="true" />Sign out
          </button>
        </div>
      </header>
      <div className="layout">
        <aside className="sidebar">
          <nav aria-label="Main navigation">
            {s.warehouses && <NavLink to="/warehouses"><WarehouseIcon size={18} aria-hidden="true" />Warehouses</NavLink>}
            {s.warehouses && <NavLink to="/transfers"><Repeat2 size={18} aria-hidden="true" />Transfers</NavLink>}
            {(s.warehouses || s.projects) && <NavLink to="/insights"><ChartNoAxesCombined size={18} aria-hidden="true" />Insights</NavLink>}
            {s.projects && <NavLink to="/projects"><BriefcaseBusiness size={18} aria-hidden="true" />Projects</NavLink>}

            {(s.suppliers || s.purchaseOrders || s.grns) && <div className="sidebar-section">Procurement</div>}
            {s.suppliers && <NavLink to="/suppliers"><Users size={18} aria-hidden="true" />Suppliers</NavLink>}
            {s.purchaseOrders && <NavLink to="/purchase-orders"><FileText size={18} aria-hidden="true" />Purchase Orders</NavLink>}
            {s.grns && <NavLink to="/grns"><ClipboardCheck size={18} aria-hidden="true" />Goods Receipts</NavLink>}

            {(s.customers || s.quotations || s.salesOrders) && <div className="sidebar-section">Commercial</div>}
            {s.customers && <NavLink to="/customers"><Users size={18} aria-hidden="true" />Customers</NavLink>}
            {s.quotations && <NavLink to="/quotations"><FileSpreadsheet size={18} aria-hidden="true" />Quotations</NavLink>}
            {s.salesOrders && <NavLink to="/sales-orders"><ShoppingCart size={18} aria-hidden="true" />Sales Orders</NavLink>}

            {(s.analytics || s.warehouses) && <div className="sidebar-section">Reports &amp; BI</div>}
            {s.analytics && <NavLink to="/analytics"><BarChart3 size={18} aria-hidden="true" />Sales &amp; Inventory</NavLink>}
            {s.analytics && <NavLink to="/performance"><Award size={18} aria-hidden="true" />Performance</NavLink>}
            {(s.analytics || s.warehouses) && <NavLink to="/reports/stock-aging"><PackageX size={18} aria-hidden="true" />Slow/Dead Stock</NavLink>}

            {(s.supplierPortal || s.customerPortal) && <div className="sidebar-section">Portals</div>}
            {s.supplierPortal && <NavLink to="/portal/supplier"><Building2 size={18} aria-hidden="true" />Supplier Portal</NavLink>}
            {s.customerPortal && <NavLink to="/portal/customer"><UserCheck size={18} aria-hidden="true" />Customer Portal</NavLink>}
          </nav>
        </aside>
        <main id="content" className="content" tabIndex={-1}>
          <Routes>
            <Route path="/" element={<Navigate to={home} replace />} />
            <Route path="/warehouses" element={<Directory />} />
            <Route path="/warehouses/new" element={s.canCreate ? <WarehouseForm />
              : <Feedback error={new Error('Your account cannot create warehouses.')} />} />
            <Route path="/warehouses/:id" element={<WarehouseDetails canManage={s.canManage} />} />
            <Route path="/warehouses/:id/edit" element={<EditWarehouse canManage={s.canManage} />} />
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

            <Route path="/suppliers" element={s.suppliers ? <Suppliers /> : <Navigate to={home} replace />} />
            <Route path="/purchase-orders" element={s.purchaseOrders ? (
              <PurchaseOrders canRead={s.purchaseOrderRead} canManage={s.purchaseOrderManage} canApprove={s.purchaseOrderApprove} />
            ) : <Navigate to={home} replace />} />
            <Route path="/grns" element={s.grns ? <GoodsReceipts canManage={s.grnManage} /> : <Navigate to={home} replace />} />
            <Route path="/customers" element={s.customers ? <Customers canManage={s.customerManage} /> : <Navigate to={home} replace />} />
            <Route path="/quotations" element={s.quotations ? <Quotations canManage={s.quotationManage} /> : <Navigate to={home} replace />} />
            <Route path="/sales-orders" element={s.salesOrders ? <SalesOrders canManage={s.salesOrderManage} /> : <Navigate to={home} replace />} />
            <Route path="/analytics" element={s.analytics ? <SalesInventoryAnalytics /> : <Navigate to={home} replace />} />
            <Route path="/performance" element={s.analytics ? <Performance canManage={s.analyticsManage} /> : <Navigate to={home} replace />} />
            <Route path="/reports/stock-aging" element={(s.analytics || s.warehouses) ? <SlowDeadStockReport /> : <Navigate to={home} replace />} />
            <Route path="/portal/supplier" element={s.supplierPortal ? <SupplierPortal scopedSupplierId={s.supplierPortalId} /> : <Navigate to={home} replace />} />
            <Route path="/portal/customer" element={s.customerPortal ? <CustomerPortal scopedCustomerId={s.customerPortalId} /> : <Navigate to={home} replace />} />

            <Route path="*" element={<><h1>Page not found</h1><Link className="cell-link" to={home}>Go to workspace</Link></>} />
          </Routes>
        </main>
      </div>
    </AccessContext.Provider>
  );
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

  return (
    <main className="sign-in">
      <section className="panel sign-in-panel" aria-labelledby="access-title">
        <Brand />
        <h1 id="access-title">Workspace access</h1>
        <p>Enter your access token to open the inventory workspace.</p>
        <form onSubmit={signIn}>
          <label className="field"><span>Access token</span>
            <input type="password" name="accessToken" required autoComplete="off" spellCheck={false} />
          </label>
          {error && <Feedback error={error} />}
          <button className="button primary" disabled={loading}>
            {loading ? 'Checking access…' : 'Open workspace'}<ArrowRight size={17} aria-hidden="true" />
          </button>
        </form>
      </section>
    </main>
  );
}

createRoot(document.getElementById('root')!).render(<BrowserRouter><App /></BrowserRouter>);
