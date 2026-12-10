import { useCallback, useEffect, useRef, useState } from 'react';
import { createRoot } from 'react-dom/client';
import {
  Award,
  BarChart3,
  BriefcaseBusiness,
  Building2,
  ChartNoAxesCombined,
  ClipboardCheck,
  ClipboardList,
  FileSpreadsheet,
  FileText,
  LayoutDashboard,
  LockKeyhole,
  LogOut,
  Package,
  PackageX,
  Repeat2,
  ScrollText,
  ShoppingCart,
  UserCheck,
  UserCircle2,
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
import {
  AccessContext,
  type Overview,
  type Session,
  registerTokenRefresher,
  request,
  useResource,
  warehouseApi,
} from './warehouse/api';
import { Feedback, Loading } from './warehouse/ui';
import { ProjectAllocations, ProjectDispatches } from './projects/ProjectMaterials';
import ProjectRecommendations from './projects/ProjectRecommendations';
import Insights from './projects/Insights';
import ProjectReadiness from './projects/ProjectReadiness';
import ProjectReservations from './projects/ProjectReservations';
import ProjectBom from './projects/ProjectBom';
import { ProjectDirectory, ProjectRoute } from './projects/Projects';
import {
  AuthContext,
  type UserProfile,
  broadcastAuthEvent,
  fetchMe,
  logoutRequest,
  refreshTokenRequest,
  subscribeAuthEvents,
} from './auth/api';
import SignInPage, { Brand } from './auth/SignInPage';
import AccountPage from './auth/AccountPage';
import UsersPage from './admin/UsersPage';
import RolesPage from './admin/RolesPage';
import AuditLogsPage from './audit/AuditLogsPage';
import DashboardPage from './dashboard/DashboardPage';
import CatalogPage from './catalog/CatalogPage';
import ProductDetailPage from './catalog/ProductDetailPage';
import InventoryPage from './inventory/InventoryPage';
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

const overviewPath = warehouseApi + '/overview';

type ActiveSession = {
  token: string;
  overview: Session;
  profile: UserProfile;
};

function App() {
  const [session, setSession] = useState<ActiveSession>();
  const [booting, setBooting] = useState(true);
  const [signInNotice, setSignInNotice] = useState<string>();
  const refreshPromiseRef = useRef<Promise<string | null> | null>(null);

  const handleSignIn = useCallback((token: string, overview: Session, profile: UserProfile) => {
    setSignInNotice(undefined);
    setSession({ token, overview, profile });
  }, []);

  const clearSession = useCallback((notice?: string) => {
    setSession(undefined);
    setSignInNotice(notice);
  }, []);

  const refreshLocalSession = useCallback(async (): Promise<string | null> => {
    if (refreshPromiseRef.current) {
      return refreshPromiseRef.current;
    }
    const pending = (async () => {
      try {
        const auth = await refreshTokenRequest();
        const overview = await request<Session>('/api/workspace', auth.accessToken);
        setSession({ token: auth.accessToken, overview, profile: auth.user });
        return auth.accessToken;
      } catch {
        clearSession('Your session has expired or was signed out. Please sign in again.');
        return null;
      } finally {
        refreshPromiseRef.current = null;
      }
    })();
    refreshPromiseRef.current = pending;
    return pending;
  }, [clearSession]);

  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const auth = await refreshTokenRequest();
        const overview = await request<Session>('/api/workspace', auth.accessToken);
        if (!cancelled) {
          setSession({ token: auth.accessToken, overview, profile: auth.user });
        }
      } catch {
        // No active HttpOnly refresh session; render SignIn cleanly without an error banner.
      } finally {
        if (!cancelled) {
          setBooting(false);
        }
      }
    })();
    return () => {
      cancelled = true;
    };
  }, []);

  useEffect(() => {
    if (session?.profile.source === 'local') {
      registerTokenRefresher(refreshLocalSession);
      return () => registerTokenRefresher(null);
    }
    registerTokenRefresher(null);
    return undefined;
  }, [session?.profile.source, refreshLocalSession]);

  useEffect(() => {
    return subscribeAuthEvents((event) => {
      if (session?.profile.source !== 'local') {
        return;
      }
      if (event.type === 'LOGOUT') {
        clearSession('You were signed out in another tab.');
      } else {
        clearSession('Your session expired or was revoked. Please sign in again.');
      }
    });
  }, [session?.profile.source, clearSession]);

  const reloadProfile = useCallback(async () => {
    if (!session) return;
    const [overview, profile] = await Promise.all([
      request<Session>('/api/workspace', session.token),
      fetchMe(session.token),
    ]);
    setSession((curr) => (curr ? { ...curr, overview, profile } : curr));
  }, [session]);

  async function signOut() {
    const token = session?.token;
    const isLocal = session?.profile.source === 'local';
    if (isLocal) {
      await logoutRequest(token, false);
    }
    clearSession();
  }

  if (booting) {
    return (
      <main className="sign-in">
        <section className="panel sign-in-panel">
          <Brand />
          <Loading>Checking session…</Loading>
        </section>
      </main>
    );
  }

  if (!session) {
    return <SignInPage onAuthenticated={handleSignIn} initialMessage={signInNotice} />;
  }

  const permissions = session.profile.permissions;
  const hasPermission = (perm: string) => permissions.includes(perm);
  const hasAnyPermission = (...perms: string[]) => perms.some((p) => permissions.includes(p));
  const canViewCatalog = hasAnyPermission('catalog.read', 'catalog.manage');
  const canViewInventory = hasPermission('inventory.read');
  const canViewUsers = hasAnyPermission('users.read', 'users.manage');
  const canViewRoles = hasAnyPermission('users.read', 'users.manage', 'roles.manage');
  const canViewAudit = hasAnyPermission('audit.read', 'roles.manage');
  const isPortalOnly = (session.overview.supplierPortal || session.overview.customerPortal)
    && !session.overview.warehouses && !session.overview.projects && !canViewCatalog && !canViewInventory;

  const s = session.overview;
  const home = s.warehouses
    ? '/warehouses'
    : s.projects
      ? '/projects'
      : canViewInventory
        ? '/inventory'
        : canViewCatalog
          ? '/catalog'
          : s.suppliers
            ? '/suppliers'
            : s.purchaseOrders
              ? '/purchase-orders'
              : s.grns
                ? '/grns'
                : s.customers
                  ? '/customers'
                  : s.quotations
                    ? '/quotations'
                    : s.salesOrders
                      ? '/sales-orders'
                      : s.analytics
                        ? '/analytics'
                        : s.supplierPortal
                          ? '/portal/supplier'
                          : s.customerPortal
                            ? '/portal/customer'
                            : canViewUsers
                              ? '/admin/users'
                              : canViewAudit
                                ? '/admin/audit'
                                : '/account';

  return (
    <AuthContext.Provider
      value={{
        profile: session.profile,
        hasPermission,
        hasAnyPermission,
        reloadProfile,
        refreshSession: refreshLocalSession,
      }}
    >
      <AccessContext.Provider value={session.token}>
        <a className="skip-link" href="#content">
          Skip to main content
        </a>
        <header className="topbar">
          <Link to={home} aria-label="Soledify Systems workspace">
            <Brand />
          </Link>
          <div className="topbar-end">
            {session.overview.developmentData && <span className="sample-label">Development data</span>}
            <span className="user-pill" title={session.profile.subject}>
              {session.profile.displayName}
            </span>
            <button className="button sign-out" type="button" onClick={signOut}>
              <LogOut size={16} aria-hidden="true" />
              Sign out
            </button>
          </div>
        </header>
        <div className="layout">
          <aside className="sidebar">
            <nav aria-label="Main navigation">
              {!isPortalOnly && (
                <NavLink to="/dashboard">
                  <LayoutDashboard size={18} aria-hidden="true" />
                  Dashboard
                </NavLink>
              )}
              {session.overview.warehouses && (
                <NavLink to="/warehouses">
                  <WarehouseIcon size={18} aria-hidden="true" />
                  Warehouses
                </NavLink>
              )}
              {session.overview.warehouses && (
                <NavLink to="/transfers">
                  <Repeat2 size={18} aria-hidden="true" />
                  Transfers
                </NavLink>
              )}
              {(session.overview.warehouses || session.overview.projects) && (
                <NavLink to="/insights">
                  <ChartNoAxesCombined size={18} aria-hidden="true" />
                  Insights
                </NavLink>
              )}
              {session.overview.projects && (
                <NavLink to="/projects">
                  <BriefcaseBusiness size={18} aria-hidden="true" />
                  Projects
                </NavLink>
              )}
              {canViewCatalog && (
                <NavLink to="/catalog">
                  <Package size={18} aria-hidden="true" />
                  Catalogue
                </NavLink>
              )}
              {canViewInventory && (
                <NavLink to="/inventory">
                  <ClipboardList size={18} aria-hidden="true" />
                  Inventory
                </NavLink>
              )}
              {(s.suppliers || s.purchaseOrders || s.grns) && <div className="sidebar-section">Procurement</div>}
              {s.suppliers && (
                <NavLink to="/suppliers">
                  <Users size={18} aria-hidden="true" />
                  Suppliers
                </NavLink>
              )}
              {s.purchaseOrders && (
                <NavLink to="/purchase-orders">
                  <FileText size={18} aria-hidden="true" />
                  Purchase Orders
                </NavLink>
              )}
              {s.grns && (
                <NavLink to="/grns">
                  <ClipboardCheck size={18} aria-hidden="true" />
                  Goods Receipts
                </NavLink>
              )}
              {(s.customers || s.quotations || s.salesOrders) && <div className="sidebar-section">Commercial</div>}
              {s.customers && (
                <NavLink to="/customers">
                  <Users size={18} aria-hidden="true" />
                  Customers
                </NavLink>
              )}
              {s.quotations && (
                <NavLink to="/quotations">
                  <FileSpreadsheet size={18} aria-hidden="true" />
                  Quotations
                </NavLink>
              )}
              {s.salesOrders && (
                <NavLink to="/sales-orders">
                  <ShoppingCart size={18} aria-hidden="true" />
                  Sales Orders
                </NavLink>
              )}
              {(s.analytics || s.warehouses) && <div className="sidebar-section">Reports &amp; BI</div>}
              {s.analytics && (
                <NavLink to="/analytics">
                  <BarChart3 size={18} aria-hidden="true" />
                  Sales &amp; Inventory
                </NavLink>
              )}
              {s.analytics && (
                <NavLink to="/performance">
                  <Award size={18} aria-hidden="true" />
                  Performance
                </NavLink>
              )}
              {(s.analytics || s.warehouses) && (
                <NavLink to="/reports/stock-aging">
                  <PackageX size={18} aria-hidden="true" />
                  Slow/Dead Stock
                </NavLink>
              )}
              {(s.supplierPortal || s.customerPortal) && <div className="sidebar-section">Portals</div>}
              {s.supplierPortal && (
                <NavLink to="/portal/supplier">
                  <Building2 size={18} aria-hidden="true" />
                  Supplier Portal
                </NavLink>
              )}
              {s.customerPortal && (
                <NavLink to="/portal/customer">
                  <UserCheck size={18} aria-hidden="true" />
                  Customer Portal
                </NavLink>
              )}
              {canViewUsers && (
                <NavLink to="/admin/users">
                  <Users size={18} aria-hidden="true" />
                  Users
                </NavLink>
              )}
              {canViewRoles && (
                <NavLink to="/admin/roles">
                  <LockKeyhole size={18} aria-hidden="true" />
                  Roles
                </NavLink>
              )}
              {canViewAudit && (
                <NavLink to="/admin/audit">
                  <ScrollText size={18} aria-hidden="true" />
                  Audit Logs
                </NavLink>
              )}
              <NavLink to="/account">
                <UserCircle2 size={18} aria-hidden="true" />
                Account
              </NavLink>
            </nav>
          </aside>
          <main id="content" className="content" tabIndex={-1}>
            {session.profile.mustChangePassword && session.profile.source === 'local' && (
              <div className="feedback feedback-error password-banner" role="status">
                <span>
                  Password update recommended: please update your initial or reset password in{' '}
                  <Link className="cell-link" to="/account">
                    Account &amp; Access
                  </Link>
                  .
                </span>
              </div>
            )}
            <Routes>
              <Route path="/" element={<Navigate to={home} replace />} />
              <Route path="/dashboard" element={<DashboardPage />} />
              <Route path="/warehouses" element={<Directory />} />
              <Route
                path="/warehouses/new"
                element={
                  session.overview.canCreate ? (
                    <WarehouseForm />
                  ) : (
                    <Feedback error={new Error('Your account cannot create warehouses.')} />
                  )
                }
              />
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
              <Route path="/catalog" element={<CatalogPage />} />
              <Route path="/catalog/products/:id" element={<ProductDetailPage />} />
              <Route path="/inventory" element={<InventoryPage />} />
              <Route path="/suppliers" element={s.suppliers ? <Suppliers /> : <Navigate to={home} replace />} />
              <Route
                path="/purchase-orders"
                element={
                  s.purchaseOrders ? (
                    <PurchaseOrders
                      canRead={s.purchaseOrderRead}
                      canManage={s.purchaseOrderManage}
                      canApprove={s.purchaseOrderApprove}
                    />
                  ) : (
                    <Navigate to={home} replace />
                  )
                }
              />
              <Route path="/grns" element={s.grns ? <GoodsReceipts canManage={s.grnManage} /> : <Navigate to={home} replace />} />
              <Route path="/customers" element={s.customers ? <Customers canManage={s.customerManage} /> : <Navigate to={home} replace />} />
              <Route path="/quotations" element={s.quotations ? <Quotations canManage={s.quotationManage} /> : <Navigate to={home} replace />} />
              <Route path="/sales-orders" element={s.salesOrders ? <SalesOrders canManage={s.salesOrderManage} /> : <Navigate to={home} replace />} />
              <Route path="/analytics" element={s.analytics ? <SalesInventoryAnalytics /> : <Navigate to={home} replace />} />
              <Route path="/performance" element={s.analytics ? <Performance canManage={s.analyticsManage} /> : <Navigate to={home} replace />} />
              <Route path="/reports/stock-aging" element={s.analytics || s.warehouses ? <SlowDeadStockReport /> : <Navigate to={home} replace />} />
              <Route
                path="/portal/supplier"
                element={s.supplierPortal ? <SupplierPortal scopedSupplierId={s.supplierPortalId} /> : <Navigate to={home} replace />}
              />
              <Route
                path="/portal/customer"
                element={s.customerPortal ? <CustomerPortal scopedCustomerId={s.customerPortalId} /> : <Navigate to={home} replace />}
              />
              <Route path="/admin/users" element={<UsersPage />} />
              <Route path="/admin/roles" element={<RolesPage />} />
              <Route
                path="/admin/audit"
                element={
                  canViewAudit ? (
                    <AuditLogsPage />
                  ) : (
                    <Feedback error={new Error('Your account cannot view audit logs.')} />
                  )
                }
              />
              <Route
                path="/account"
                element={
                  <AccountPage
                    onPasswordChanged={() => {
                      broadcastAuthEvent({ type: 'SESSION_ENDED', reason: 'password-changed' });
                      clearSession('Password changed. Sign in with your new password.');
                    }}
                  />
                }
              />
              <Route
                path="*"
                element={
                  <>
                    <h1>Page not found</h1>
                    <Link className="cell-link" to={home}>
                      Return to workspace
                    </Link>
                  </>
                }
              />
            </Routes>
          </main>
        </div>
      </AccessContext.Provider>
    </AuthContext.Provider>
  );
}

function Directory() {
  const overview = useResource<Overview>(overviewPath);
  if (overview.error) return <Feedback error={overview.error} retry={overview.reload} />;
  if (!overview.value) return <Loading>Loading warehouse overview…</Loading>;
  return <WarehouseOverview overview={overview.value} />;
}

createRoot(document.getElementById('root')!).render(
  <BrowserRouter>
    <App />
  </BrowserRouter>,
);
