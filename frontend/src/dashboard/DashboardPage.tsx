import { AlertTriangle, BriefcaseBusiness, ClipboardCheck, Layers3, Package, RefreshCw, ShoppingCart, Warehouse as WarehouseIcon } from 'lucide-react';
import { Link } from 'react-router-dom';
import { formatDate, formatMoney } from '../shared/exportDownload';
import { quantity, timestamp, useResource } from '../warehouse/api';
import { Empty, Feedback, Loading, PageHeading } from '../warehouse/ui';

type WarehouseMetrics = {
  totalWarehouses: number;
  activeWarehouses: number;
  skuCount: number;
  totalPhysicalUnits: number;
  totalAvailableUnits: number;
  totalReservedUnits: number;
  totalIncomingUnits: number;
  totalOutgoingUnits: number;
  lowStockPositions: number;
  pendingTransfers: number;
  totalInventoryValue?: number | null;
  costRedacted: boolean;
};

type ProcurementMetrics = {
  activeSuppliers?: number | null;
  draftPurchaseOrders?: number | null;
  submittedPurchaseOrders?: number | null;
  openPurchaseOrders?: number | null;
  draftGrns?: number | null;
  postedGrnsLast30Days?: number | null;
};

type CommercialMetrics = {
  activeCustomers?: number | null;
  openQuotations?: number | null;
  draftSalesOrders?: number | null;
  confirmedSalesOrders?: number | null;
  shippedSalesOrdersLast30Days?: number | null;
  salesRevenueLast30Days?: number | null;
};

type ProjectMetrics = {
  totalProjects: number;
  activeProjects: number;
  completedProjects: number;
  activeReservations: number;
};

type CatalogMetrics = {
  categories: number;
  products: number;
  variants: number;
};

type RecentMovement = {
  id: number;
  warehouseCode: string;
  warehouseName: string;
  binCode: string;
  sku: string;
  material: string;
  movementType: string;
  quantityDelta: number;
  reference: string;
  actor: string;
  occurredAt: string;
};

type DashboardSummary = {
  actor: string;
  generatedAt: string;
  warehouseAll: boolean;
  costVisible: boolean;
  warehouse?: WarehouseMetrics | null;
  procurement?: ProcurementMetrics | null;
  commercial?: CommercialMetrics | null;
  projects?: ProjectMetrics | null;
  catalog?: CatalogMetrics | null;
  recentMovements?: RecentMovement[];
};

export default function DashboardPage() {
  const { value, loading, error, reload } = useResource<DashboardSummary>('/api/dashboard/summary');

  if (loading && !value) return <Loading>Loading unified dashboard…</Loading>;
  if (error) return <Feedback error={error} retry={reload} />;
  if (!value) return <Empty>Dashboard metrics are unavailable.</Empty>;

  const hasAnySection = Boolean(
    value.warehouse || value.procurement || value.commercial || value.projects || value.catalog,
  );

  return (
    <section>
      <PageHeading
        title="Unified Operations Dashboard"
        description={
          value.warehouseAll
            ? 'Cross-module summary across warehouses, procurement, commercial sales, projects, and stock movements.'
            : 'Scoped summary filtered strictly to your assigned warehouses and projects.'
        }
        action={
          <div className="actions">
            <small className="muted">Last updated: {timestamp(value.generatedAt)}</small>
            <button className="button" type="button" onClick={reload}>
              <RefreshCw size={16} aria-hidden="true" />
              Refresh
            </button>
          </div>
        }
      />

      {!hasAnySection && (
        <section className="panel">
          <Empty>No operational KPIs are visible for your current permission set.</Empty>
        </section>
      )}

      {value.warehouse && (
        <section aria-label="Warehouse and stock KPIs">
          <div className="metrics">
            <article className="metric">
              <div className="metric-label">
                <WarehouseIcon size={17} aria-hidden="true" />
                Active Warehouses
              </div>
              <div className="metric-value">{quantity(value.warehouse.activeWarehouses)}</div>
              <div className="muted">of {quantity(value.warehouse.totalWarehouses)} scoped sites</div>
            </article>
            <article className="metric">
              <div className="metric-label">
                <Layers3 size={17} aria-hidden="true" />
                Inventory Valuation
              </div>
              <div className="metric-value">
                {value.warehouse.costRedacted || value.warehouse.totalInventoryValue == null
                  ? 'Restricted'
                  : formatMoney(value.warehouse.totalInventoryValue)}
              </div>
              <div className="muted">
                {value.warehouse.costRedacted
                  ? 'Requires inventory.cost.read'
                  : `${quantity(value.warehouse.skuCount)} stocked SKUs`}
              </div>
            </article>
            <article className="metric">
              <div className="metric-label">
                <Package size={17} aria-hidden="true" />
                Available / Physical
              </div>
              <div className="metric-value">{quantity(value.warehouse.totalAvailableUnits)}</div>
              <div className="muted">
                {quantity(value.warehouse.totalPhysicalUnits)} physical · {quantity(value.warehouse.totalReservedUnits)} reserved
              </div>
            </article>
            <article className="metric">
              <div className="metric-label">
                <AlertTriangle size={17} aria-hidden="true" />
                Shortages &amp; Transfers
              </div>
              <div className="metric-value">{quantity(value.warehouse.lowStockPositions)}</div>
              <div className="muted">{quantity(value.warehouse.pendingTransfers)} pending transfer(s)</div>
            </article>
          </div>
        </section>
      )}

      <div className="grid-two">
        {value.procurement && (
          <section className="panel">
            <div className="panel-header">
              <div className="panel-title">
                <ClipboardCheck size={18} aria-hidden="true" />
                <h2>Procurement &amp; Receiving</h2>
              </div>
              <Link className="cell-link" to="/purchase-orders">Open POs</Link>
            </div>
            <div className="metrics">
              {value.procurement.draftPurchaseOrders != null && (
                <div className="metric">
                  <div className="metric-label">Draft / Submitted POs</div>
                  <div className="metric-value">
                    {quantity(value.procurement.draftPurchaseOrders)} / {quantity(value.procurement.submittedPurchaseOrders ?? 0)}
                  </div>
                </div>
              )}
              {value.procurement.openPurchaseOrders != null && (
                <div className="metric">
                  <div className="metric-label">Open for GRN</div>
                  <div className="metric-value">{quantity(value.procurement.openPurchaseOrders)}</div>
                </div>
              )}
              {value.procurement.draftGrns != null && (
                <div className="metric">
                  <div className="metric-label">Draft GRNs / 30d Posted</div>
                  <div className="metric-value">
                    {quantity(value.procurement.draftGrns)} / {quantity(value.procurement.postedGrnsLast30Days ?? 0)}
                  </div>
                </div>
              )}
              {value.procurement.activeSuppliers != null && (
                <div className="metric">
                  <div className="metric-label">Active Suppliers</div>
                  <div className="metric-value">{quantity(value.procurement.activeSuppliers)}</div>
                </div>
              )}
            </div>
          </section>
        )}

        {value.commercial && (
          <section className="panel">
            <div className="panel-header">
              <div className="panel-title">
                <ShoppingCart size={18} aria-hidden="true" />
                <h2>Commercial &amp; Sales Orders</h2>
              </div>
              <Link className="cell-link" to="/sales-orders">Open Sales Orders</Link>
            </div>
            <div className="metrics">
              {value.commercial.confirmedSalesOrders != null && (
                <div className="metric">
                  <div className="metric-label">Confirmed / To Ship</div>
                  <div className="metric-value">{quantity(value.commercial.confirmedSalesOrders)}</div>
                  <div className="muted">{quantity(value.commercial.draftSalesOrders ?? 0)} draft(s)</div>
                </div>
              )}
              {value.commercial.salesRevenueLast30Days != null && (
                <div className="metric">
                  <div className="metric-label">30d Sales Revenue</div>
                  <div className="metric-value">{formatMoney(value.commercial.salesRevenueLast30Days)}</div>
                  <div className="muted">{quantity(value.commercial.shippedSalesOrdersLast30Days ?? 0)} shipped/delivered</div>
                </div>
              )}
              {value.commercial.openQuotations != null && (
                <div className="metric">
                  <div className="metric-label">Open Quotations</div>
                  <div className="metric-value">{quantity(value.commercial.openQuotations)}</div>
                </div>
              )}
              {value.commercial.activeCustomers != null && (
                <div className="metric">
                  <div className="metric-label">Active Customers</div>
                  <div className="metric-value">{quantity(value.commercial.activeCustomers)}</div>
                </div>
              )}
            </div>
          </section>
        )}

        {value.projects && (
          <section className="panel">
            <div className="panel-header">
              <div className="panel-title">
                <BriefcaseBusiness size={18} aria-hidden="true" />
                <h2>Projects &amp; Allocations</h2>
              </div>
              <Link className="cell-link" to="/projects">Open Projects</Link>
            </div>
            <div className="metrics">
              <div className="metric">
                <div className="metric-label">Active Projects</div>
                <div className="metric-value">{quantity(value.projects.activeProjects)}</div>
                <div className="muted">of {quantity(value.projects.totalProjects)} visible</div>
              </div>
              <div className="metric">
                <div className="metric-label">Active Reservations</div>
                <div className="metric-value">{quantity(value.projects.activeReservations)}</div>
                <div className="muted">{quantity(value.projects.completedProjects)} completed</div>
              </div>
            </div>
          </section>
        )}

        {value.catalog && (
          <section className="panel">
            <div className="panel-header">
              <div className="panel-title">
                <Package size={18} aria-hidden="true" />
                <h2>Product Catalogue</h2>
              </div>
              <Link className="cell-link" to="/catalog">Open Catalogue</Link>
            </div>
            <div className="metrics">
              <div className="metric">
                <div className="metric-label">Products &amp; SKUs</div>
                <div className="metric-value">{quantity(value.catalog.variants)}</div>
                <div className="muted">
                  {quantity(value.catalog.products)} products across {quantity(value.catalog.categories)} categories
                </div>
              </div>
            </div>
          </section>
        )}
      </div>

      {value.recentMovements && (
        <section className="panel" aria-labelledby="recent-movements-heading">
          <div className="panel-header">
            <h2 id="recent-movements-heading">Recent Authoritative Stock Movements</h2>
            <Link className="cell-link" to="/inventory">View ledger</Link>
          </div>
          {value.recentMovements.length === 0 ? (
            <Empty>No stock movements recorded in your scoped warehouses.</Empty>
          ) : (
            <div className="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th>When</th>
                    <th>Warehouse / Bin</th>
                    <th>SKU</th>
                    <th>Type</th>
                    <th className="numeric">Qty Delta</th>
                    <th>Reference</th>
                    <th>Actor</th>
                  </tr>
                </thead>
                <tbody>
                  {value.recentMovements.map((m) => (
                    <tr key={m.id}>
                      <td>{formatDate(m.occurredAt)}</td>
                      <td><strong>{m.warehouseCode}</strong> <small>{m.binCode}</small></td>
                      <td><strong>{m.sku}</strong><small>{m.material}</small></td>
                      <td><span className="status">{m.movementType}</span></td>
                      <td className="numeric">{quantity(m.quantityDelta)}</td>
                      <td>{m.reference}</td>
                      <td>{m.actor}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>
      )}
    </section>
  );
}
