import { PieChart } from '../shared/Charts';
import SalesTrend from './SalesTrend';
import { useContext, useState } from 'react';
import { BarChart3, Download, Package, RefreshCw, TrendingUp } from 'lucide-react';
import { AccessContext, quantity, queryPath, useResource } from '../warehouse/api';
import { Feedback, Loading } from '../warehouse/ui';
import { downloadExport, formatMoney } from '../shared/exportDownload';

type NamedMetric = { label: string; count: number; value?: number | null };
type TopProduct = { variantId: number; sku: string; material: string; unitsSold: number; revenue: number };
type TopCustomer = { customerId: number; code: string; companyName: string; orderCount: number; revenue: number };
type TrendPoint = { date: string; orderCount: number; revenue: number };
type WarehouseOption = { id: number; code: string; name: string };

type AnalyticsOverview = {
  periodDays: number;
  warehouseId: number | null;
  totalSalesRevenue: number;
  salesOrderCount: number;
  averageOrderValue: number;
  quotationCount: number;
  convertedQuotationCount: number;
  quoteConversionRate: number;
  fulfillmentRate: number;
  procurementSpend: number;
  totalInventoryValue?: number | null;
  totalPhysicalUnits: number;
  totalAvailableUnits: number;
  totalReservedUnits: number;
  totalIncomingUnits: number;
  lowStockPositions: number;
  salesByStatus: NamedMetric[];
  inventoryByCategory: NamedMetric[];
  inventoryByWarehouse: NamedMetric[];
  movementBreakdown: NamedMetric[];
  topProducts: TopProduct[];
  topCustomers: TopCustomer[];
  salesTrend: TrendPoint[];
};

const API = '/api/analytics';

function BarPanel({ title, items, moneyValues = true, fillClass = '' }: {
  title: string;
  items: NamedMetric[];
  moneyValues?: boolean;
  fillClass?: string;
}) {
  const max = Math.max(1, ...items.map((i) => i.value ?? i.count ?? 0));
  return (
    <section className="panel">
      <div className="panel-header"><h2>{title}</h2></div>
      {items.length === 0 ? (
        <p className="empty">No data recorded in this range.</p>
      ) : (
        <div className="bar-list">
          {items.map((item) => {
            const metricVal = item.value;
            const restricted = moneyValues && metricVal == null;
            const fillNumerator = metricVal != null ? metricVal : item.count;
            return (
              <div className="bar-row" key={item.label}>
                <div className="bar-label">
                  <span><strong>{item.label.replaceAll('_', ' ')}</strong> ({item.count})</span>
                  <span>{restricted ? 'Restricted' : (moneyValues ? formatMoney(metricVal) : quantity(metricVal ?? 0))}</span>
                </div>
                <div className="bar-track">
                  <div className={`bar-fill ${fillClass}`} style={{ width: `${Math.max(0, (fillNumerator / max) * 100)}%` }} />
                </div>
              </div>
            );
          })}
        </div>
      )}
    </section>
  );
}

export default function SalesInventoryAnalytics() {
  const token = useContext(AccessContext);
  const [days, setDays] = useState(30);
  const [warehouseId, setWarehouseId] = useState('');
  const [exportError, setExportError] = useState<Error>();

  const { value: warehouses } = useResource<WarehouseOption[]>(`${API}/warehouses`);
  const { value, error, reload } = useResource<AnalyticsOverview>(
    queryPath(`${API}/overview`, { days, warehouseId: warehouseId || undefined }),
  );

  async function exportFile(kind: 'pdf' | 'excel') {
    setExportError(undefined);
    try {
      const path = queryPath(`${API}/export/${kind}`, { days, warehouseId: warehouseId || undefined });
      await downloadExport(path, token, `sales-inventory-analytics.${kind === 'pdf' ? 'pdf' : 'xlsx'}`);
    } catch (failure) {
      setExportError(failure as Error);
    }
  }

  if (error) return <Feedback error={error} retry={reload} />;
  if (!value) return <Loading>Loading sales &amp; inventory analytics…</Loading>;

  return (
    <section>
      <div className="page-heading">
        <div>
          <p className="eyebrow">INTELLIGENCE</p>
          <h1>Sales &amp; Inventory Analytics</h1>
          <p>Revenue performance, quotation conversion, warehouse valuation, and stock movement velocity.</p>
        </div>
        <div className="actions">
          <select aria-label="Period" value={days} onChange={(e) => setDays(Number(e.target.value))}>
            <option value={7}>Last 7 days</option>
            <option value={30}>Last 30 days</option>
            <option value={90}>Last 90 days</option>
            <option value={365}>Last 365 days</option>
          </select>
          <select aria-label="Warehouse filter" value={warehouseId} onChange={(e) => setWarehouseId(e.target.value)}>
            <option value="">All warehouses</option>
            {(warehouses ?? []).map((w) => <option key={w.id} value={w.id}>{w.code} · {w.name}</option>)}
          </select>
          <button className="button" type="button" onClick={reload}><RefreshCw size={16} aria-hidden="true" /> Refresh</button>
          <button className="button" type="button" onClick={() => exportFile('pdf')}><Download size={16} aria-hidden="true" /> PDF</button>
          <button className="button" type="button" onClick={() => exportFile('excel')}><Download size={16} aria-hidden="true" /> Excel</button>
        </div>
      </div>

      {exportError && <Feedback error={exportError} />}

      <div className="metrics">
        <div className="metric">
          <div className="metric-label"><TrendingUp size={16} aria-hidden="true" /> Sales Revenue ({value.periodDays}d)</div>
          <div className="metric-value">{formatMoney(value.totalSalesRevenue)}</div>
          <div className="muted">{value.salesOrderCount} order(s) · AOV {formatMoney(value.averageOrderValue)}</div>
        </div>
        <div className="metric">
          <div className="metric-label"><BarChart3 size={16} aria-hidden="true" /> Quote Conversion</div>
          <div className="metric-value">{value.quoteConversionRate}%</div>
          <div className="muted">{value.convertedQuotationCount} of {value.quotationCount} quotes converted</div>
        </div>
        <div className="metric">
          <div className="metric-label"><Package size={16} aria-hidden="true" /> Inventory Valuation</div>
          <div className="metric-value">
            {value.totalInventoryValue == null ? 'Restricted' : formatMoney(value.totalInventoryValue)}
          </div>
          <div className="muted">
            {value.totalInventoryValue == null ? 'Requires inventory.cost.read · ' : ''}
            {quantity(value.totalAvailableUnits)} avail / {quantity(value.totalPhysicalUnits)} physical
          </div>
        </div>
        <div className="metric">
          <div className="metric-label">Procurement Spend ({value.periodDays}d)</div>
          <div className="metric-value">{formatMoney(value.procurementSpend)}</div>
          <div className="muted">{value.lowStockPositions} low-stock bin(s) · {value.fulfillmentRate}% fulfillment</div>
        </div>
      </div>

      <SalesTrend days={value.salesTrend} />
      <div className="grid-two">
        <BarPanel title="Inventory Value by Category" items={value.inventoryByCategory} />
        <BarPanel title="Inventory Value by Warehouse" items={value.inventoryByWarehouse} fillClass="orange" />
        <PieChart title="Sales Orders by Status" unit="orders" items={value.salesByStatus.map(item => ({
          label: item.label.replaceAll('_', ' ').toLowerCase(), value: item.count,
          detail: item.value == null ? undefined : formatMoney(item.value),
        }))} />
        <BarPanel title="Stock Movements (Units)" items={value.movementBreakdown} moneyValues={false} />
      </div>

      <div className="grid-two" style={{ marginTop: 18 }}>
        <section className="panel">
          <div className="panel-header"><h2>Top Selling Products</h2></div>
          <div className="table-wrap">
            <table>
              <thead>
                <tr><th>SKU</th><th>Material</th><th className="numeric">Units</th><th className="numeric">Revenue</th></tr>
              </thead>
              <tbody>
                {value.topProducts.map((p) => (
                  <tr key={p.variantId}>
                    <td><strong>{p.sku}</strong></td>
                    <td>{p.material}</td>
                    <td className="numeric">{quantity(p.unitsSold)}</td>
                    <td className="numeric">{formatMoney(p.revenue)}</td>
                  </tr>
                ))}
                {value.topProducts.length === 0 && <tr><td colSpan={4}>No product sales in this period.</td></tr>}
              </tbody>
            </table>
          </div>
        </section>

        <section className="panel">
          <div className="panel-header"><h2>Top Customers</h2></div>
          <div className="table-wrap">
            <table>
              <thead>
                <tr><th>Code</th><th>Customer</th><th className="numeric">Orders</th><th className="numeric">Revenue</th></tr>
              </thead>
              <tbody>
                {value.topCustomers.map((c) => (
                  <tr key={c.customerId}>
                    <td><strong>{c.code}</strong></td>
                    <td>{c.companyName}</td>
                    <td className="numeric">{c.orderCount}</td>
                    <td className="numeric">{formatMoney(c.revenue)}</td>
                  </tr>
                ))}
                {value.topCustomers.length === 0 && <tr><td colSpan={4}>No customer orders in this period.</td></tr>}
              </tbody>
            </table>
          </div>
        </section>
      </div>
    </section>
  );
}
