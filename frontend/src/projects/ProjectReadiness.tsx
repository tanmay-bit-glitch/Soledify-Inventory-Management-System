import { PieChart } from '../shared/Charts';
import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { type Page, quantity, queryPath, useResource } from '../warehouse/api';
import { BackLink, Empty, Feedback, Loading, PageHeading, Pagination, Table } from '../warehouse/ui';

const labels = { READY: 'Ready', PARTIALLY_READY: 'Partially ready', NOT_READY: 'Not ready', AT_RISK: 'At risk' } as const;
type Status = keyof typeof labels;
type Summary = { status: Status; percent: number; materialLines: number; fulfilledLines: number;
  shortageLines: number; criticalShortages: number; delayRiskLines: number; warningDays: number };
type Material = { id: number; sku: string; material: string; unit: string; requiredQuantity: number;
  dispatchedQuantity: number; outstanding: number; validReserved: number; shortage: number; readinessWeight: number;
  requiredBy: string; percent: number; critical: boolean };
type Report = { summary: Summary; materials: Page<{ material: Material; delayRisk: boolean }> };
type Supply = {
  warehouses: { id: number; code: string; name: string; available: number; incoming: number }[];
  pendingTransfers: { id: number; source: string; destination: string; status: string; quantity: number }[];
  alternatives: { variantId: number; sku: string; material: string; specifications: string | null }[];
  deliveries: { orderId: number; warehouseCode: string; warehouseName: string; deliveryDate: string; outstanding: number }[];
  warehouseScopeAvailable: boolean;
};

export default function ProjectReadiness() {
  const { id } = useParams();
  return <ReadinessPage key={id} projectId={id!} />;
}

function ReadinessPage({ projectId }: { projectId: string }) {
  const projectPath = '/api/projects/' + projectId;
  const base = projectPath + '/readiness';
  const project = useResource<{ name: string; deadline: string }>(projectPath);
  const [page, setPage] = useState(0);
  const [shortages, setShortages] = useState(false);
  const [criticalOnly, setCriticalOnly] = useState(false);
  const [supply, setSupply] = useState<Material>();
  const report = useResource<Report>(queryPath(base, { page, shortages, criticalOnly }));

  if (project.error) return <Feedback error={project.error} retry={project.reload} />;
  if (!project.value) return <Loading />;

  return <>
    <BackLink to={'/projects/' + projectId}>Project details</BackLink>
    <PageHeading title="Material readiness" description={project.value.name} action={<div className="actions">
      <Link className="button" to={'/projects/' + projectId + '/bom'}>Bill of materials</Link>
      <Link className="button" to={'/projects/' + projectId + '/reservations'}>Stock reservations</Link>
      <button className="button" type="button" onClick={report.reload}>Refresh</button>
    </div>} />
    {report.loading && <Loading />}
    {report.error && <Feedback error={report.error} retry={report.reload} />}
    {report.value && <>
      <section className="metrics" aria-label="Readiness summary">
        <div className="metric"><h2 className="metric-label">Material readiness</h2>
          <div className="metric-value">{quantity(report.value.summary.percent)}%</div>
          <span>{labels[report.value.summary.status]}</span></div>
        <div className="metric"><h2 className="metric-label">Critical shortages</h2>
          <div className="metric-value">{report.value.summary.criticalShortages}</div>
          <span>{report.value.summary.shortageLines} shortages total</span></div>
        <div className="metric"><h2 className="metric-label">Fully dispatched lines</h2>
          <div className="metric-value">{report.value.summary.fulfilledLines} / {report.value.summary.materialLines}</div></div>
        <div className="metric"><h2 className="metric-label">Lines at risk</h2>
          <div className="metric-value">{report.value.summary.delayRiskLines}</div>
          <span>Project deadline {project.value.deadline}</span></div>
      </section>
      <PieChart title="Material dispatch progress" unit="material lines" items={[
        { label: 'Fully dispatched', value: report.value.summary.fulfilledLines },
        { label: 'Awaiting full dispatch', value: report.value.summary.materialLines - report.value.summary.fulfilledLines },
      ]} />
      {report.value.summary.delayRiskLines > 0 && <p role="status">
        Uncovered materials may delay this project. The warning window is {report.value.summary.warningDays} days.
      </p>}
      <section className="panel">
        <div className="panel-header"><h2>Material coverage</h2><div className="filters">
          <label className="checkbox"><input type="checkbox" checked={shortages}
            onChange={(event) => { setShortages(event.target.checked); setPage(0); }} />Shortages only</label>
          <label className="checkbox"><input type="checkbox" checked={criticalOnly}
            onChange={(event) => { setCriticalOnly(event.target.checked); setPage(0); }} />Critical only</label>
        </div></div>
        {report.value.materials.items.length ? <Table label="Material coverage"
          headers={['Material', 'Required by', 'Outstanding', 'Reserved', 'Dispatched', 'Shortage', 'Readiness', 'Supply']}>
          {report.value.materials.items.map(({ material: row, delayRisk }) => <tr key={row.id}>
            <td><strong>{row.sku}</strong><small>{row.material}</small>
              <small>{row.critical ? 'Critical · ' : ''}Weight {quantity(row.readinessWeight)}</small></td>
            <td>{row.requiredBy}{delayRisk && <small>Delay risk</small>}</td>
            <td>{quantity(row.outstanding)} {row.unit}</td><td>{quantity(row.validReserved)} {row.unit}</td>
            <td>{quantity(row.dispatchedQuantity)} {row.unit}</td><td>{quantity(row.shortage)} {row.unit}</td>
            <td><div className="percent"><progress aria-label={'Readiness for ' + row.sku} value={row.percent} max={100} />
              <span>{quantity(row.percent)}%</span></div></td>
            <td><div className="actions"><button className="button" type="button" onClick={() => setSupply(row)}>View supply</button>
              <Link className="button" to={'/projects/' + projectId + '/bom/' + row.id + '/recommendations'}>Recommendations</Link></div></td>
          </tr>)}
        </Table> : <Empty>{report.value.summary.materialLines ? 'No materials match these filters.' : 'Add BOM items to calculate material readiness.'}</Empty>}
        <Pagination data={report.value.materials} onPage={setPage} />
      </section>
    </>}
    {supply && <SupplyPanel key={supply.id} base={base} material={supply} onClose={() => setSupply(undefined)} />}
  </>;
}

function SupplyPanel({ base, material, onClose }: { base: string; material: Material; onClose: () => void }) {
  const supply = useResource<Supply>(base + '/' + material.id + '/supply');
  return <section className="panel info-panel">
    <div className="panel-title"><h2>{material.sku} supply</h2><button className="button" type="button" onClick={onClose}>Close</button></div>
    {supply.loading && <Loading />}
    {supply.error && <Feedback error={supply.error} retry={supply.reload} />}
    {supply.value && <>
      {supply.value.warehouses.length ? <Table label="Warehouse supply" headers={['Warehouse', 'Confirmed available', 'Forecast incoming']}>
        {supply.value.warehouses.map((warehouse) => <tr key={warehouse.id}><td>{warehouse.code} · {warehouse.name}</td>
          <td>{quantity(warehouse.available)} {material.unit}</td><td>{quantity(warehouse.incoming)} {material.unit}</td></tr>)}
      </Table> : <Empty>Warehouse stock is unavailable within your access scope.</Empty>}
      <h3>Pending transfers</h3>
      {supply.value.pendingTransfers.length ? <>
        <p>Transfer quantities can overlap with forecast incoming stock.</p>
        <Table label="Pending transfers" headers={['Transfer', 'Route', 'Status', 'Outstanding']}>
          {supply.value.pendingTransfers.map((transfer) => <tr key={transfer.id}>
            <td><Link className="cell-link" to={'/transfers/' + transfer.id}>TR-{transfer.id}</Link></td>
            <td>{transfer.source} → {transfer.destination}</td><td>{transfer.status.replaceAll('_',' ').toLowerCase()}</td>
            <td>{quantity(transfer.quantity)} {material.unit}</td></tr>)}
        </Table>
      </> : <Empty>{supply.value.warehouseScopeAvailable ? 'No visible pending transfers match this material.' : 'Transfer information is unavailable within your access scope.'}</Empty>}
      <h3>Expected procurement deliveries</h3>
      {supply.value.deliveries.length ? <Table label="Expected procurement deliveries"
        headers={['Purchase order', 'Warehouse', 'Expected date', 'Outstanding']}>
        {supply.value.deliveries.map((delivery) => <tr key={delivery.orderId}>
          <td>PO-{delivery.orderId}</td><td>{delivery.warehouseCode} · {delivery.warehouseName}</td>
          <td>{delivery.deliveryDate}</td><td>{quantity(delivery.outstanding)} {material.unit}</td>
        </tr>)}
      </Table> : <Empty>{supply.value.warehouseScopeAvailable ? 'No expected deliveries for this material.' :
          'Delivery information is unavailable within your access scope.'}</Empty>}
      <h3>Catalog alternatives</h3>
      {supply.value.alternatives.length ? <ul>{supply.value.alternatives.map((alternative) => <li key={alternative.variantId}>
        <strong>{alternative.sku}</strong> · {alternative.material}{alternative.specifications && ' · ' + alternative.specifications}
      </li>)}</ul> : <Empty>No alternatives match the catalog compatibility profile.</Empty>}
    </>}
  </section>;
}
