import { useState } from 'react';
import { Link } from 'react-router-dom';
import { type Page, quantity, queryPath, useResource } from '../warehouse/api';
import { Empty, Feedback, Loading, PageHeading, Pagination, SearchField, Table } from '../warehouse/ui';

type Risk = { id: number; code: string; name: string; deadline: string; earliestShortage: string; shortages: number;
  criticalShortages: number; delayRiskLines: number; pendingTransfers: number | null };
type Signals = { canForecast: boolean; canReadProjects: boolean; warehouses: {id: number;code: string;name: string}[];
  warningDays: number; procurementConnected: boolean; risks: Page<Risk> };
const confidence = { INSUFFICIENT_HISTORY: 'Insufficient history', LIMITED: 'Limited', MODERATE: 'Moderate' } as const;
type Material = { warehouseId: number; warehouse: string; warehouseCode: string; variantId: number; sku: string; material: string;
  unit: string; available: number; incoming: number; reorderPoint: number; observedDemand: number; activeWeeks: number;
  historyStart: string; historyEnd: string; leadDays: number; supplierLeadKnown: boolean; reason: string;
  forecast: { demand: number | null; low: number | null; high: number | null; confidence: keyof typeof confidence };
  restock: { historyDemand: number | null; projectDemand: number | null; planningDemand: number; quantity: number } };
type Forecast = { horizonDays: number; historyWeeks: number; projectDemandVisible: boolean; rows: Page<Material> };

function units(value: number | null, unit: string) {
  return value === null ? 'Unavailable' : quantity(value) + ' ' + unit;
}

export default function Insights() {
  const insights = useResource<Signals>('/api/insights');
  return <>
    <PageHeading title="Forecasting and insights" description="Review demand estimates, restock suggestions, and project shortages." />
    {insights.loading && <Loading />}
    {insights.error && <Feedback error={insights.error} retry={insights.reload} />}
    {insights.value && <>
      {insights.value.canForecast && <DemandPanel warehouses={insights.value.warehouses} />}
      {insights.value.canReadProjects && <RiskPanel initial={insights.value} />}
    </>}
  </>;
}

function RiskPanel({ initial }: { initial: Signals }) {
  const [page, setPage] = useState(0);
  const [atRiskOnly, setAtRiskOnly] = useState(false);
  const isDefault = !page && !atRiskOnly;
  const result = useResource<Signals>(isDefault ? null : queryPath('/api/insights', { page, atRiskOnly }));
  const risks = (isDefault ? initial : result.value)?.risks;
  return <section className="panel">
    <div className="panel-header"><h2>Project material risk</h2>
      <label className="checkbox"><input type="checkbox" checked={atRiskOnly}
        onChange={(event) => { setAtRiskOnly(event.target.checked); setPage(0); }} />Delay risk only</label>
    </div>
    <p className="empty">Warning window {initial.warningDays} days.
      {!initial.procurementConnected && ' Supplier delivery dates are unavailable until the shared procurement API is connected.'}</p>
    {result.loading && <Loading />}
    {result.error && <Feedback error={result.error} retry={result.reload} />}
    {risks && <>
      {risks.items.length ? <Table label="Project material risk"
        headers={['Project', 'First shortage due', 'Project deadline', 'Shortages', 'Critical', 'Delay risk', 'Visible pending transfers', 'Actions']}>
        {risks.items.map((risk) => <tr key={risk.id}><td><strong>{risk.name}</strong><small>{risk.code}</small></td>
          <td>{risk.earliestShortage}</td><td>{risk.deadline}</td><td>{risk.shortages}</td><td>{risk.criticalShortages}</td>
          <td>{risk.delayRiskLines ? risk.delayRiskLines + ' lines at risk' : 'Monitor'}</td>
          <td>{risk.pendingTransfers === null ? 'Unavailable' : risk.pendingTransfers}</td>
          <td><Link className="cell-link" to={'/projects/' + risk.id + '/readiness'}>Inspect materials</Link></td></tr>)}
      </Table> : <Empty>{atRiskOnly ? 'No visible projects have a delay warning.' : 'No visible open projects have material shortages.'}</Empty>}
      <Pagination data={risks} onPage={setPage} />
    </>}
  </section>;
}

function DemandPanel({ warehouses }: { warehouses: Signals['warehouses'] }) {
  const [warehouse, setWarehouse] = useState('');
  const [search, setSearch] = useState('');
  const [horizonDays, setHorizon] = useState(28);
  const [page, setPage] = useState(0);
  const [selected, setSelected] = useState<{ warehouseId: number; variantId: number }>();
  const forecast = useResource<Forecast>(queryPath('/api/forecasts', { warehouseId: warehouse, search, page, horizonDays }));
  const detail = forecast.value?.rows.items.find((row) => row.warehouseId === selected?.warehouseId && row.variantId === selected?.variantId);
  return <>
    <section className="panel">
      <div className="panel-header"><h2>Demand and replenishment</h2><div className="filters">
        <SearchField label="Search forecast materials" value={search} onChange={(value) => { setSearch(value); setPage(0); }} />
        <select aria-label="Forecast warehouse" value={warehouse} onChange={(event) => { setWarehouse(event.target.value); setPage(0); }}>
          <option value="">All accessible warehouses</option>
          {warehouses.map((site) => <option value={site.id} key={site.id}>{site.code} · {site.name}</option>)}
        </select>
        <select aria-label="Forecast horizon" value={horizonDays} onChange={(event) => { setHorizon(Number(event.target.value)); setPage(0); }}>
          {[7,14,28,56,90].map((days) => <option value={days} key={days}>{days} days</option>)}
        </select>
      </div></div>
      {forecast.loading && <Loading />}
      {forecast.error && <Feedback error={forecast.error} retry={forecast.reload} />}
      {forecast.value && <>
        <p className="empty">Rule-based estimates from {forecast.value.historyWeeks} complete weeks of recorded outbound demand.
          {!forecast.value.projectDemandVisible && ' Your project scope does not include project demand.'}</p>
        {forecast.value.rows.items.length ? <Table label="Demand forecasts"
          headers={['Material', 'Warehouse', 'Demand history', 'Estimated demand', 'Confirmed stock', 'Forecast incoming', 'Suggested restock', 'Details']}>
          {forecast.value.rows.items.map((row) => <tr key={row.warehouseId + '-' + row.variantId}>
            <td><strong>{row.sku}</strong><small>{row.material}</small></td><td>{row.warehouseCode}<small>{row.warehouse}</small></td>
            <td>{row.activeWeeks} of {forecast.value?.historyWeeks} weeks with demand<small>{units(row.observedDemand,row.unit)} observed</small></td>
            <td>{row.forecast.demand === null ? 'No estimate' : units(row.forecast.demand,row.unit)}
              <small>{confidence[row.forecast.confidence]}</small></td>
            <td>{units(row.available,row.unit)}</td><td>{units(row.incoming,row.unit)}</td>
            <td>{units(row.restock.quantity,row.unit)}</td><td><button className="button" type="button"
              aria-label={'View forecast for ' + row.sku + ' at ' + row.warehouseCode}
              onClick={() => setSelected({ warehouseId: row.warehouseId, variantId: row.variantId })}>View</button></td>
          </tr>)}
        </Table> : <Empty>No materials match this warehouse view.</Empty>}
        <Pagination data={forecast.value.rows} onPage={setPage} />
      </>}
    </section>
    {detail && <section className="panel info-panel">
      <div className="panel-title"><h2>{detail.sku} · {detail.warehouse}</h2>
        <button className="button" type="button" onClick={() => setSelected(undefined)}>Close details</button></div>
      <dl className="site-fields">
        <div><dt>History dates</dt><dd>{detail.historyStart} to {detail.historyEnd}</dd></div>
        <div><dt>Observed range scaled to forecast horizon</dt>
          <dd>{detail.forecast.low === null ? 'Insufficient history' : units(detail.forecast.low,detail.unit) + ' to ' + units(detail.forecast.high,detail.unit)}</dd></div>
        <div><dt>Lead time</dt><dd>{detail.leadDays} days · {detail.supplierLeadKnown ? 'Supplier planning record' : 'Default planning assumption'}</dd></div>
        <div><dt>Estimated demand during lead time</dt><dd>{units(detail.restock.historyDemand,detail.unit)}</dd></div>
        <div><dt>Visible project shortages due within lead time</dt><dd>{units(detail.restock.projectDemand,detail.unit)}</dd></div>
        <div><dt>Planning demand</dt><dd>{units(detail.restock.planningDemand,detail.unit)}</dd></div>
        <div><dt>Reorder stock</dt><dd>{units(detail.reorderPoint,detail.unit)}</dd></div>
      </dl>
      <p>{detail.reason}</p>
      <p>Suggested quantities are for review. Forecast incoming stock is shown separately.</p>
    </section>}
  </>;
}
