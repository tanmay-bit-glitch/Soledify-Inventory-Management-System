import { useContext, useState, type FormEvent } from 'react';
import { Boxes, MapPin, Pencil, Plus } from 'lucide-react';
import { Link, useLocation, useParams, useSearchParams } from 'react-router-dom';
import {
  AccessContext, ApiError, type LocationKind, type StorageLocation, type Warehouse, capacityUnits,
  quantity, request, useResource, warehouseApi,
} from './api';
import { HistoryPanel, InventoryPanel } from './InventoryPanels';
import { BackLink, Empty, Feedback, Loading, PageHeading, Percent, Status, Table } from './ui';

const tabs = {
  inventory: 'Inventory',
  locations: 'Storage locations',
  movements: 'Stock movements',
  activity: 'Activity history',
} as const;

const kinds: Record<LocationKind, string> = { ZONE: 'Zone', RACK: 'Rack', BIN: 'Bin' };
const parentKinds = { ZONE: null, RACK: 'ZONE', BIN: 'RACK' } as const;

export default function WarehouseDetails({ canManage }: { canManage: boolean }) {
  const { id } = useParams();
  return <Site key={id} id={id!} canManage={canManage} />;
}

function Site({ id, canManage }: { id: string; canManage: boolean }) {
  const base = warehouseApi + '/' + id;
  const warehouse = useResource<Warehouse>(base);
  const locations = useResource<StorageLocation[]>(warehouse.value ? base + '/locations' : null);
  const [params, setParams] = useSearchParams();
  const location = useLocation();
  const notice = location.state?.notice as string | undefined;
  const currentTab = params.get('tab');
  const tab = Object.hasOwn(tabs, currentTab ?? '') ? currentTab as keyof typeof tabs : 'inventory';
  const token = useContext(AccessContext);
  const [deactivating, setDeactivating] = useState(false);
  const [error, setError] = useState<Error>();

  async function deactivate() {
    if (!window.confirm('Deactivate this warehouse? Its stock and history will remain visible.')) return;
    setError(undefined);
    setDeactivating(true);
    try {
      await request<Warehouse>(base + '/deactivate', token, { method: 'POST' });
      warehouse.reload();
    } catch (failure) {
      setError(failure as Error);
    } finally {
      setDeactivating(false);
    }
  }

  if (warehouse.error) return <><BackLink to="/warehouses">Warehouse overview</BackLink><Feedback error={warehouse.error} retry={warehouse.reload} /></>;
  if (!warehouse.value) return <Loading>Loading warehouse…</Loading>;
  const site = warehouse.value;

  return <>
    <BackLink to="/warehouses">Warehouse overview</BackLink>
    <PageHeading title={site.name} description={site.code}
      action={canManage && <div className="actions">
        <Link className="button" to={'/warehouses/' + id + '/edit'}><Pencil size={16} aria-hidden="true" />Edit warehouse</Link>
        {site.active && <button type="button" className="button danger" onClick={deactivate} disabled={deactivating || warehouse.loading}>
          {deactivating ? 'Deactivating…' : 'Deactivate'}
        </button>}
      </div>} />
    {notice && <p className="feedback success" role="status">{notice}</p>}
    {error && <Feedback error={error} />}
    <div className="detail-summary">
      <section className="panel info-panel" aria-labelledby="site-info">
        <div className="panel-title"><MapPin size={18} aria-hidden="true" /><h2 id="site-info">Site information</h2><Status active={site.active} /></div>
        <dl className="site-fields">
          <div><dt>Address</dt><dd>{site.address}<br />{site.city}, {site.region} {site.postalCode}<br />{site.country}</dd></div>
          <div><dt>Manager</dt><dd>{site.managerName ?? 'Unassigned'}</dd></div>
          <div><dt>Warehouse contact</dt><dd>
            {site.contactName || site.contactEmail || site.contactPhone ? <>
              {site.contactName && <span>{site.contactName}</span>}
              {site.contactEmail && <a href={'mailto:' + site.contactEmail}>{site.contactEmail}</a>}
              {site.contactPhone && <a href={'tel:' + site.contactPhone}>{site.contactPhone}</a>}
            </> : 'Unconfigured'}
          </dd></div>
        </dl>
      </section>
      <section className="panel info-panel" aria-labelledby="capacity-info">
        <div className="panel-title"><Boxes size={19} aria-hidden="true" /><h2 id="capacity-info">Capacity and utilization</h2></div>
        <dl className="site-fields">
          <div><dt>Utilization</dt><dd><Percent value={site.utilizationPercent} /></dd></div>
          {site.capacityUnit && <div><dt>In use / configured</dt>
            <dd>{quantity(site.usedCapacity)} / {quantity(site.capacity)} {capacityUnits[site.capacityUnit]}</dd></div>}
        </dl>
      </section>
    </div>
    <nav className="tabs" aria-label="Warehouse details">
      {Object.entries(tabs).map(([key, label]) =>
        <button className={tab === key ? 'selected' : ''} aria-current={tab === key ? 'true' : undefined}
          type="button" onClick={() => setParams({ tab: key })} key={key}>{label}</button>)}
    </nav>
    {tab === 'inventory' && <>
      {locations.error && <Feedback error={locations.error} retry={locations.reload} />}
      <InventoryPanel base={base} locations={locations.value ?? []} />
    </>}
    {tab === 'locations' && <>
      {locations.loading && !locations.value && <Loading>Loading storage locations…</Loading>}
      {locations.error && <Feedback error={locations.error} retry={locations.reload} />}
      {locations.value && <LocationsPanel base={base} locations={locations.value} editable={site.active && canManage}
        reload={locations.reload} />}
    </>}
    {(tab === 'movements' || tab === 'activity') && <HistoryPanel key={tab} base={base} kind={tab} />}
  </>;
}

function LocationsPanel({ base, locations, editable, reload }: {
  base: string; locations: StorageLocation[]; editable: boolean; reload: () => void;
}) {
  const [adding, setAdding] = useState(false);
  const [notice, setNotice] = useState('');
  const names = new Map(locations.map((item) => [item.id, item.code + ' · ' + item.name]));
  return <section className="panel" aria-labelledby="locations-title">
    <div className="panel-header"><h2 id="locations-title">Storage locations</h2>
      {editable && !adding && <button type="button" className="button" onClick={() => setAdding(true)}><Plus size={17} aria-hidden="true" />Add location</button>}
    </div>
    {notice && <p className="feedback success" role="status">{notice}</p>}
    {adding && <LocationForm base={base} locations={locations} dismiss={() => setAdding(false)} saved={() => {
      setAdding(false);
      setNotice('Storage location created.');
      reload();
    }} />}
    {locations.length ? <Table label="Storage locations" headers={['Location', 'Type', 'Parent']}>
      {locations.map((item) => <tr key={item.id}>
        <td><strong>{item.name}</strong><small>{item.code}</small></td>
        <td>{kinds[item.kind]}</td><td>{item.parentId === null ? '—' : names.get(item.parentId)}</td>
      </tr>)}
    </Table> : <Empty>No storage locations have been set up.</Empty>}
  </section>;
}

function LocationForm({ base, locations, dismiss, saved }: {
  base: string; locations: StorageLocation[]; dismiss: () => void; saved: () => void;
}) {
  const [kind, setKind] = useState<LocationKind>('ZONE');
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<Error>();
  const token = useContext(AccessContext);
  const parents = locations.filter((item) => item.kind === parentKinds[kind]);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const parentId = form.get('parentId');
    setSaving(true);
    setError(undefined);
    try {
      await request<StorageLocation>(base + '/locations', token, {
        method: 'POST',
        body: JSON.stringify({ kind, code: form.get('code'), name: form.get('name'),
          parentId: parentId ? Number(parentId) : null }),
      });
      saved();
    } catch (failure) {
      setError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  const fieldErrors = error instanceof ApiError ? error.fields : {};
  return <form className="location-form" onSubmit={submit}>
    {error && <Feedback error={error} />}
    <div className="form-grid">
      <label className="field"><span>Location type</span><select value={kind} onChange={(event) => setKind(event.target.value as LocationKind)}>
        {Object.entries(kinds).map(([key, name]) => <option value={key} key={key}>{name}</option>)}
      </select></label>
      <label className="field"><span>Location code</span><input name="code" required maxLength={24} pattern={'[A-Za-z0-9][A-Za-z0-9_\\-]{0,23}'} />
        {fieldErrors.code && <small className="field-error">{fieldErrors.code}</small>}
      </label>
      <label className="field"><span>Location name</span><input name="name" required maxLength={120} />
        {fieldErrors.name && <small className="field-error">{fieldErrors.name}</small>}
      </label>
      {kind !== 'ZONE' && <label className="field"><span>Parent location</span>
        <select name="parentId" key={kind} defaultValue="" required>
          <option value="">{parents.length ? 'Select a parent' : 'No parent locations available'}</option>
          {parents.map((parent) => <option key={parent.id} value={parent.id}>{parent.code} · {parent.name}</option>)}
        </select></label>}
    </div>
    <div className="actions"><button type="button" className="button" disabled={saving} onClick={dismiss}>Cancel</button>
      <button className="button primary" disabled={saving || (kind !== 'ZONE' && !parents.length)}>{saving ? 'Saving…' : 'Save location'}</button></div>
  </form>;
}
