import { PieChart } from '../shared/Charts';
import { useState } from 'react';
import { buildOperationsReport, type DashboardSummary } from './operationsReport';
import { AlertTriangle, ArrowUpRight, Download, Layers3, Package, RefreshCw, Warehouse as WarehouseIcon } from 'lucide-react';
import { Link } from 'react-router-dom';
import { formatDate, formatMoney } from '../shared/exportDownload';
import { quantity, timestamp, useResource } from '../warehouse/api';
import { Empty, Feedback, Loading, PageHeading } from '../warehouse/ui';

export default function DashboardPage() {
  const { value, loading, error, reload } = useResource<DashboardSummary>('/api/dashboard/summary');

  const [exporting, setExporting] = useState(false);
  const [exportError, setExportError] = useState<Error>();

  if (loading && !value) return <Loading>Loading unified dashboard…</Loading>;
  if (error) return <Feedback error={error} retry={reload} />;
  if (!value) return <Empty>Dashboard metrics are unavailable.</Empty>;

  const report = buildOperationsReport(value);

  async function downloadSummary() {
    setExporting(true);
    setExportError(undefined);
    try {
      const { downloadOperationsPdf } = await import('./operationsPdf');
      await downloadOperationsPdf(report);
    } catch {
      setExportError(new Error('The PDF could not be downloaded. Please try again.'));
    } finally {
      setExporting(false);
    }
  }

  return (
    <section className="operations-dashboard">
      <PageHeading
        featured
        title="Unified Operations Dashboard"
        description={
          value.warehouseAll
            ? 'Monitor stock, incoming orders, sales and project allocations in one place.'
            : 'Monitor stock and activity for your assigned warehouses and projects.'
        }
        action={
          <div className="dashboard-refresh">
            <div className="actions">
              {value.warehouse && <Link className="button primary" to="/warehouses">
                View warehouses <ArrowUpRight size={17} aria-hidden="true" />
              </Link>}
              <button className="button" type="button" onClick={downloadSummary} disabled={exporting}>
                <Download size={16} aria-hidden="true" />{exporting ? 'Preparing PDF…' : 'Download summary PDF'}
              </button>
              <button className="button" type="button" onClick={reload} disabled={loading}>
                <RefreshCw size={16} aria-hidden="true" />
                {loading ? 'Refreshing…' : 'Refresh'}
              </button>
            </div>
            <small className="muted">Updated {timestamp(value.generatedAt)}</small>
          </div>
        }
      />

      {exportError && <Feedback error={exportError} />}
      {!report.sections.length && (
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

      {report.stock.length > 0 && (
        <div className="grid-two dashboard-charts">
        <figure className="panel stock-figure">
          <figcaption><h2>Stock by status</h2><p className="muted">Units across your visible warehouses. Each bar uses the same scale.</p></figcaption>
          <dl>{report.stock.map((bar) => <div className="stock-row" key={bar.label}>
            <dt>{bar.label}</dt>
            <dd>
              <span className="stock-track" aria-hidden="true">
                <i style={{ left: bar.start + '%', width: bar.width + '%', background: bar.color }} />
                <i className="stock-zero" style={{ left: bar.zero + '%' }} />
              </span>
              <strong>{quantity(bar.value)}</strong>
            </dd>
          </div>)}</dl>
        </figure>
        <PieChart title="On-hand stock allocation" items={report.onHand} unit="units" />
        </div>
      )}

      {report.sections.length > 0 && <section className="operations-summary" aria-labelledby="operations-summary">
        <h2 id="operations-summary">Operations summary</h2>
        {report.highlights && <p className="report-highlights">{report.highlights}</p>}
        <div className="grid-two">
          {report.sections.map((section) => <article className="panel" key={section.title}>
            <div className="panel-header">
              <h3>{section.title}</h3>
              <Link className="cell-link" to={section.path}>{section.link}</Link>
            </div>
            <dl>{section.rows.map(([label, display]) => <div key={label}><dt>{label}</dt><dd>{display}</dd></div>)}</dl>
          </article>)}
        </div>
      </section>}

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
                      <td className={m.quantityDelta > 0 ? 'numeric quantity-in' : 'numeric'}>
                        {m.quantityDelta > 0 && '+'}{quantity(m.quantityDelta)}
                      </td>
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
