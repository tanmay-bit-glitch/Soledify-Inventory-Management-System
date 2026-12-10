import { PieChart } from '../shared/Charts';
import { useContext, useState } from 'react';
import { AlertTriangle, Download, RefreshCw, Search } from 'lucide-react';
import { AccessContext, quantity, queryPath, useResource } from '../warehouse/api';
import { Feedback, Loading } from '../warehouse/ui';
import { downloadExport, formatDate, formatMoney } from '../shared/exportDownload';

type WarehouseOption = { id: number; code: string; name: string };
type StockAgingItem = {
  positionId: number;
  warehouseId: number;
  warehouseCode: string;
  warehouseName: string;
  binCode: string;
  variantId: number;
  sku: string;
  material: string;
  category: string;
  unit: string;
  physical: number;
  available: number;
  unitCost?: number | null;
  stockValue?: number | null;
  lastOutboundDate: string | null;
  daysSinceLastMovement: number;
  outboundInWindow: number;
  classification: 'DEAD' | 'SLOW' | 'HEALTHY';
  recommendation: string;
};

type StockAgingReport = {
  slowDays: number;
  deadDays: number;
  slowMaxOutbound: number;
  totalPositions: number;
  deadCount: number;
  deadStockValue?: number | null;
  slowCount: number;
  slowStockValue?: number | null;
  healthyCount: number;
  healthyStockValue?: number | null;
  items: StockAgingItem[];
};

const API = '/api/reports/stock-aging';

export default function SlowDeadStockReport() {
  const token = useContext(AccessContext);
  const [warehouseId, setWarehouseId] = useState('');
  const [classification, setClassification] = useState('');
  const [slowDays, setSlowDays] = useState(30);
  const [deadDays, setDeadDays] = useState(90);
  const [slowMaxOutbound, setSlowMaxOutbound] = useState(5);
  const [search, setSearch] = useState('');
  const [exportError, setExportError] = useState<Error>();

  const { value: warehouses } = useResource<WarehouseOption[]>(`${API}/warehouses`);
  const reportPath = queryPath(API, {
    warehouseId: warehouseId || undefined,
    classification: classification || undefined,
    slowDays,
    deadDays,
    slowMaxOutbound,
    search,
  });
  const { value, error, reload } = useResource<StockAgingReport>(reportPath);

  async function exportFile(kind: 'pdf' | 'excel') {
    setExportError(undefined);
    try {
      const path = queryPath(`${API}/export/${kind}`, {
        warehouseId: warehouseId || undefined,
        classification: classification || undefined,
        slowDays,
        deadDays,
        slowMaxOutbound,
        search,
      });
      await downloadExport(path, token, `slow-dead-stock-report.${kind === 'pdf' ? 'pdf' : 'xlsx'}`);
    } catch (failure) {
      setExportError(failure as Error);
    }
  }

  if (error) return <Feedback error={error} retry={reload} />;
  if (!value) return <Loading>Analyzing inventory aging…</Loading>;

  const costRestricted = value.deadStockValue == null && value.slowStockValue == null && value.healthyStockValue == null;

  return (
    <section>
      <div className="page-heading">
        <div>
          <p className="eyebrow">INVENTORY HEALTH</p>
          <h1>Slow &amp; Dead Stock Reports</h1>
          <p>Identify stagnant SKUs, quantify capital locked in aging stock, and plan liquidation or transfers.</p>
        </div>
        <div className="actions">
          <button className="button" type="button" onClick={reload}><RefreshCw size={16} aria-hidden="true" /> Refresh</button>
          <button className="button" type="button" onClick={() => exportFile('pdf')}><Download size={16} aria-hidden="true" /> Export PDF</button>
          <button className="button" type="button" onClick={() => exportFile('excel')}><Download size={16} aria-hidden="true" /> Export Excel</button>
        </div>
      </div>

      {exportError && <Feedback error={exportError} />}

      <div className="metrics">
        <div className="metric">
          <div className="metric-label"><AlertTriangle size={16} aria-hidden="true" /> Dead Stock ({value.deadCount})</div>
          <div className="metric-value">{costRestricted ? 'Restricted' : formatMoney(value.deadStockValue)}</div>
          <div className="muted">
            {costRestricted ? 'Requires inventory.cost.read · ' : ''}No outbound movement &ge; {value.deadDays} days
          </div>
        </div>
        <div className="metric">
          <div className="metric-label">Slow Moving ({value.slowCount})</div>
          <div className="metric-value">{costRestricted ? 'Restricted' : formatMoney(value.slowStockValue)}</div>
          <div className="muted">&le; {value.slowMaxOutbound} units out in {value.slowDays} days</div>
        </div>
        <div className="metric">
          <div className="metric-label">Healthy Turnover ({value.healthyCount})</div>
          <div className="metric-value">{costRestricted ? 'Restricted' : formatMoney(value.healthyStockValue)}</div>
        </div>
        <div className="metric">
          <div className="metric-label">Positions Analyzed</div>
          <div className="metric-value">{value.totalPositions}</div>
        </div>
      </div>

      <PieChart title="Stock positions by turnover" unit="positions" items={[
        { label: 'Healthy', value: value.healthyCount }, { label: 'Slow moving', value: value.slowCount },
        { label: 'Dead stock', value: value.deadCount, color: '#a75550' },
      ]} />
      <div className="panel">
        <div className="toolbar">
          <div className="filters">
            <label className="search-field">
              <Search size={16} aria-hidden="true" />
              <input value={search} onChange={(e) => setSearch(e.target.value)} placeholder="Search SKU, material, bin…"
                aria-label="Search stock report" />
            </label>
            <select aria-label="Classification" value={classification} onChange={(e) => setClassification(e.target.value)}>
              <option value="">All classifications</option>
              <option value="DEAD">Dead Stock</option>
              <option value="SLOW">Slow Moving</option>
              <option value="HEALTHY">Healthy</option>
            </select>
            <select aria-label="Warehouse" value={warehouseId} onChange={(e) => setWarehouseId(e.target.value)}>
              <option value="">All warehouses</option>
              {(warehouses ?? []).map((w) => <option key={w.id} value={w.id}>{w.code} · {w.name}</option>)}
            </select>
            <label className="field" style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
              <span>Slow days</span>
              <input type="number" min="1" max="365" style={{ width: 76 }} value={slowDays}
                onChange={(e) => setSlowDays(Math.max(1, Number(e.target.value) || 30))} />
            </label>
            <label className="field" style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
              <span>Dead days</span>
              <input type="number" min="1" max="730" style={{ width: 76 }} value={deadDays}
                onChange={(e) => setDeadDays(Math.max(1, Number(e.target.value) || 90))} />
            </label>
            <label className="field" style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
              <span>Max out</span>
              <input type="number" min="0" step="1" style={{ width: 76 }} value={slowMaxOutbound}
                onChange={(e) => setSlowMaxOutbound(Math.max(0, Number(e.target.value) || 0))} />
            </label>
          </div>
        </div>

        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Warehouse / Bin</th>
                <th>SKU / Material</th>
                <th>Category</th>
                <th className="numeric">Physical</th>
                <th className="numeric">Stock Value</th>
                <th>Last Outbound</th>
                <th className="numeric">Idle Days</th>
                <th className="numeric">Window Out</th>
                <th>Status</th>
                <th>Recommendation</th>
              </tr>
            </thead>
            <tbody>
              {value.items.map((item) => (
                <tr key={item.positionId}>
                  <td><strong>{item.warehouseCode}</strong><small>{item.binCode}</small></td>
                  <td><strong>{item.sku}</strong><small>{item.material}</small></td>
                  <td>{item.category}</td>
                  <td className="numeric">{quantity(item.physical)} {item.unit}</td>
                  <td className="numeric">{item.stockValue == null ? 'Restricted' : formatMoney(item.stockValue)}</td>
                  <td>{item.lastOutboundDate ? formatDate(item.lastOutboundDate) : 'Never'}</td>
                  <td className="numeric">{item.daysSinceLastMovement}</td>
                  <td className="numeric">{quantity(item.outboundInWindow)}</td>
                  <td><span className={`status status-${item.classification.toLowerCase()}`}>{item.classification}</span></td>
                  <td><small>{item.recommendation}</small></td>
                </tr>
              ))}
              {value.items.length === 0 && <tr><td colSpan={10}>No stock positions match these filters.</td></tr>}
            </tbody>
          </table>
        </div>
      </div>
    </section>
  );
}
