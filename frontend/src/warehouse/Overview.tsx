import { useState } from 'react';
import { Activity as ActivityIcon, ArrowDownLeft, ArrowUpRight, Boxes, Building2, CircleAlert, Layers3, Plus, Repeat2, Warehouse as WarehouseIcon } from 'lucide-react';
import { Link } from 'react-router-dom';
import { type Overview, type Page, type Warehouse, queryPath, quantity, useResource, warehouseApi } from './api';
import { Empty, Feedback, Loading, PageHeading, Pagination, Percent, SearchField, Status, Table } from './ui';

const directoryPageSize = 10;

export default function WarehouseOverview({ overview }: { overview: Overview }) {
  const [search, setSearch] = useState('');
  const [status, setStatus] = useState('');
  const [page, setPage] = useState(0);
  const warehouses = useResource<Page<Warehouse>>(queryPath(warehouseApi, {
    search, active: status, page, size: directoryPageSize,
  }));

  const costRestricted = overview.stock.inventoryValue == null;
  const formattedInventoryValue = costRestricted
    ? 'Restricted'
    : new Intl.NumberFormat('en-IN', { style: 'currency', currency: overview.currency, maximumFractionDigits: 2 }).format(overview.stock.inventoryValue!);

  const stats = [
    { label: 'Warehouses', value: quantity(overview.totalWarehouses), sub: quantity(overview.activeWarehouses) + ' active', icon: Building2 },
    { label: 'Inventory value', value: formattedInventoryValue, sub: costRestricted ? 'Requires inventory.cost.read' : undefined, icon: Layers3 },
    { label: 'Material SKUs', value: quantity(overview.stock.materialSkus), icon: Boxes },
    { label: 'Average utilization', value: overview.averageUtilization === null ? '—' : quantity(overview.averageUtilization) + '%',
      sub: quantity(overview.measuredWarehouses) + ' active sites measured', icon: ActivityIcon },
  ];
  const quantities = [
    { label: 'Reserved', value: overview.stock.reservedSkus, icon: Layers3, suffix: 'SKUs' },
    { label: 'Available', value: overview.stock.availableSkus, icon: Boxes, suffix: 'SKUs' },
    { label: 'Incoming', value: overview.stock.incomingSkus, icon: ArrowDownLeft, suffix: 'SKUs' },
    { label: 'Outgoing', value: overview.stock.outgoingSkus, icon: ArrowUpRight, suffix: 'SKUs' },
    { label: 'Pending transfers', value: overview.stock.pendingTransfers, icon: Repeat2, suffix: '' },
    { label: 'Critical shortages', value: overview.stock.criticalShortages, icon: CircleAlert, suffix: 'items' },
  ];

  return <>
    <PageHeading featured title="Warehouse overview" description="Check stock, find storage sites and track transfers."
      action={<div className="actions">
        {overview.canCreate && <Link className="button primary" to="/warehouses/new"><Plus size={18} aria-hidden="true" />Add warehouse</Link>}
        <Link className="button" to="/transfers">View transfers<ArrowUpRight size={17} aria-hidden="true" /></Link>
      </div>} />
    <section className="metrics" aria-label="Warehouse metrics">
      {stats.map(({ label, value, sub, icon: Icon }) => <article className="metric" key={label}>
        <div className="metric-label"><Icon size={17} aria-hidden="true" />{label}</div>
        <div className="metric-value">{value}</div>
        {sub && <div className="muted">{sub}</div>}
      </article>)}
    </section>
    <section className="panel inventory-summary" aria-labelledby="inventory-summary">
      <h2 id="inventory-summary">Inventory summary</h2>
      <dl>{quantities.map(({ label, value, icon: Icon, suffix }) => <div key={label}>
        <dt><Icon size={16} aria-hidden="true" />{label}</dt>
        <dd>{value === null ? <span className="muted">Unavailable</span> : <>{quantity(value)} <span className="muted">{suffix}</span></>}</dd>
      </div>)}</dl>
    </section>
    <section className="panel" aria-labelledby="warehouse-directory">
      <div className="panel-header"><div className="panel-title"><WarehouseIcon size={19} aria-hidden="true" /><h2 id="warehouse-directory">Warehouse directory</h2></div>
        <div className="filters">
          <SearchField label="Search warehouses" value={search} onChange={(value) => { setSearch(value); setPage(0); }} />
          <select aria-label="Warehouse status" value={status} onChange={(event) => { setStatus(event.target.value); setPage(0); }}>
            <option value="">All statuses</option><option value="true">Active</option><option value="false">Inactive</option>
          </select>
        </div>
      </div>
      {warehouses.loading && <Loading>Loading warehouses…</Loading>}
      {warehouses.error && <Feedback error={warehouses.error} retry={warehouses.reload} />}
      {warehouses.value && <>
        {warehouses.value.items.length ? <Table label="Warehouse directory" headers={['Warehouse', 'Location', 'Manager', 'Utilization', 'Status']}>
          {warehouses.value.items.map((warehouse) => <tr key={warehouse.id}>
            <td><Link className="cell-link" to={'/warehouses/' + warehouse.id}>{warehouse.name}</Link><small>{warehouse.code}</small></td>
            <td>{warehouse.city}<small>{warehouse.region}, {warehouse.country}</small></td>
            <td>{warehouse.managerName ?? 'Unassigned'}</td>
            <td><Percent value={warehouse.utilizationPercent} /></td>
            <td><Status active={warehouse.active} /></td>
          </tr>)}
        </Table> : <Empty>{search || status ? 'No warehouses match these filters.' : 'No warehouses are available.'}</Empty>}
        <Pagination data={warehouses.value} onPage={setPage} />
      </>}
    </section>
  </>;
}
