import { useContext, useRef, useState, type FormEvent } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { AccessContext, type Page, quantity, queryPath, request, timestamp, useResource } from '../warehouse/api';
import { BackLink, Empty, Feedback, Loading, PageHeading, Pagination, Table } from '../warehouse/ui';

const statuses = { ALLOCATED: 'Allocated', DISPATCHED: 'Dispatched', CANCELLED: 'Cancelled' } as const;
type Status = keyof typeof statuses;
type Allocation = {
  id: number; reservationId: number; warehouseId: number; warehouse: string; bin: string; sku: string; material: string;
  unit: string; quantity: number; dispatchedQuantity: number; remaining: number; status: Status; owner: string;
  expiresAt: string; createdAt: string; cancelledBy: string | null; cancelledAt: string | null; cancellationReason: string | null;
};
type Reservation = { id: number; sku: string; warehouse: string; bin: string; unit: string; quantity: number; version: number; expiresAt: string };
type Dispatch = {
  id: number; warehouse: string; destination: string; reference: string; remarks: string | null;
  actor: string; dispatchedAt: string;
};
type Details = { dispatch: Dispatch; items: { allocationId: number; sku: string; material: string; bin: string; unit: string; quantity: number }[] };

export function ProjectAllocations() {
  const { id } = useParams();
  return <AllocationPage key={id} id={id!} />;
}

function AllocationPage({ id }: { id: string }) {
  const base = '/api/projects/' + id;
  const path = base + '/allocations';
  const token = useContext(AccessContext);
  const project = useResource<{ name: string; site: string }>(base);
  const options = useResource<{ canManage: boolean; projectOpen: boolean }>(path + '/options');
  const [status, setStatus] = useState('');
  const [page, setPage] = useState(0);
  const [showReserve, setShowReserve] = useState(false);
  const [selected, setSelected] = useState<Allocation[]>([]);
  const [shipping, setShipping] = useState(false);
  const [error, setError] = useState<Error>();
  const [working, setWorking] = useState(false);
  const [notice, setNotice] = useState('');
  const cancelKeys = useRef(new Map<number, string>());
  const result = useResource<Page<Allocation>>(queryPath(path, { status, page }));

  async function cancel(allocation: Allocation) {
    if (!window.confirm('Cancel the unshipped portion of this allocation? Its reservation will remain active.')) return;
    setError(undefined);
    setNotice('');
    setWorking(true);
    const key = cancelKeys.current.get(allocation.id) ?? crypto.randomUUID();
    cancelKeys.current.set(allocation.id, key);
    try {
      await request<Allocation>(path + '/' + allocation.id + '/cancel', token, {
        method: 'POST', headers: { 'Idempotency-Key': key },
      });
      setSelected((previous) => previous.filter((item) => item.id !== allocation.id));
      setNotice('Allocation cancelled.');
      result.reload();
    } catch (failure) { setError(failure as Error); }
    finally { setWorking(false); }
  }

  if (project.error) return <Feedback error={project.error} retry={project.reload} />;
  if (options.error) return <Feedback error={options.error} retry={options.reload} />;
  if (!project.value || !options.value) return <Loading />;
  const { canManage, projectOpen } = options.value;

  return <>
    <BackLink to={'/projects/' + id}>Project details</BackLink>
    <PageHeading title="Material allocations" description={project.value.name} action={<div className="actions">
      <Link className="button" to={'/projects/' + id + '/reservations'}>Stock reservations</Link>
      <Link className="button" to={'/projects/' + id + '/dispatches'}>Dispatches</Link>
      {canManage && projectOpen && <button className="button primary" type="button" onClick={() => {
        setShowReserve(!showReserve); setShipping(false);
      }}>{showReserve ? 'Close allocation form' : 'Allocate stock'}</button>}
    </div>} />
    {notice && <p role="status">{notice}</p>}
    {error && <Feedback error={error} />}
    {showReserve && <AllocateForm base={base} onSave={() => {
      setShowReserve(false); setNotice('Allocation saved.'); setStatus(''); setPage(0); result.reload();
    }} />}
    {shipping && <DispatchForm base={base} projectId={id} site={project.value.site} picks={selected}
      onClose={() => setShipping(false)} />}
    <section className="panel">
      <div className="panel-header"><h2>Allocations</h2><div className="filters">
        {canManage && projectOpen && <button className="button primary" disabled={!selected.length || shipping}
          type="button" onClick={() => { setShipping(true); setShowReserve(false); }}>
          {selected.length ? 'Dispatch selected (' + selected.length + ')' : 'Dispatch selected'}
        </button>}
        <select aria-label="Filter allocation status" value={status} onChange={(event) => { setStatus(event.target.value); setPage(0); }}>
          <option value="">All statuses</option>{Object.entries(statuses).map(([key,value]) => <option key={key} value={key}>{value}</option>)}
        </select>
      </div></div>
      {result.error && <Feedback error={result.error} retry={result.reload} />}
      {result.loading && <Loading />}
      {result.value && <>
        {result.value.items.length ? <Table label="Material allocations"
          headers={['Dispatch', 'Material', 'Warehouse / bin', 'Allocated', 'Dispatched', 'Remaining', 'Status', 'Actions']}>
          {result.value.items.map((row) => {
            const checked = selected.some((item) => item.id === row.id);
            const canSelect = canManage && projectOpen && row.status === 'ALLOCATED' && new Date(row.expiresAt).getTime() > Date.now();
            return <tr key={row.id}><td>{canSelect && <input type="checkbox" aria-label={'Select allocation ' + row.id}
              checked={checked} disabled={shipping || (!checked && selected.length > 0
                && (selected[0].warehouseId !== row.warehouseId || selected.length === 50))}
              onChange={() => setSelected((previous) => checked ? previous.filter((item) => item.id !== row.id) : [...previous,row])} />}</td>
              <td>{row.sku}<small>{row.material} · Allocation #{row.id}</small></td><td>{row.warehouse}<small>{row.bin}</small></td>
              <td>{quantity(row.quantity)} {row.unit}</td><td>{quantity(row.dispatchedQuantity)} {row.unit}</td>
              <td>{quantity(row.remaining)} {row.unit}</td><td>{statuses[row.status]}<small>{timestamp(row.createdAt)} · {row.owner}</small>
                {row.cancelledAt && <small>{row.cancellationReason} · {row.cancelledBy} · {timestamp(row.cancelledAt)}</small>}</td>
              <td>{canManage && row.status === 'ALLOCATED' && <button className="button danger" type="button"
                disabled={working || shipping} onClick={() => cancel(row)}>Cancel allocation</button>}</td></tr>;
          })}
        </Table> : <Empty>No material allocations match this view.</Empty>}
        <Pagination data={result.value} onPage={setPage} />
      </>}
    </section>
  </>;
}

function AllocateForm({ base, onSave }: { base: string; onSave: () => void }) {
  const token = useContext(AccessContext);
  const [page, setPage] = useState(0);
  const [selected, setSelected] = useState<Reservation>();
  const [error, setError] = useState<Error>();
  const [saving, setSaving] = useState(false);
  const attempt = useRef<{ body: string; key: string } | null>(null);
  const rows = useResource<Page<Reservation>>(queryPath(base + '/reservations', { unallocated: true, page }));

  async function allocate(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!selected) return;
    const data = new FormData(event.currentTarget);
    const body = JSON.stringify({
      reservationId: selected.id, reservationVersion: selected.version, quantity: String(data.get('quantity')),
    });
    if (attempt.current?.body !== body) attempt.current = { body, key: crypto.randomUUID() };
    setSaving(true);
    setError(undefined);
    try {
      await request<Allocation>(base + '/allocations', token, {
        method: 'POST', headers: { 'Idempotency-Key': attempt.current.key }, body,
      });
      onSave();
    } catch (failure) { setError(failure as Error); }
    finally { setSaving(false); }
  }

  return <section className="panel info-panel">
    <h2>Choose an active reservation</h2>
    {rows.loading && <Loading />}
    {rows.error && <Feedback error={rows.error} retry={rows.reload} />}
    {rows.value && <>
      {rows.value.items.length ? <Table label="Unallocated reservations" headers={['SKU', 'Warehouse / bin', 'Reserved', 'Expires', 'Action']}>
        {rows.value.items.map((row) => <tr key={row.id}><td>{row.sku}<small>Reservation #{row.id}</small></td>
          <td>{row.warehouse}<small>{row.bin}</small></td><td>{quantity(row.quantity)} {row.unit}</td><td>{timestamp(row.expiresAt)}</td>
          <td><button className="button" type="button" aria-label={'Select reservation ' + row.id}
            aria-pressed={selected?.id === row.id} onClick={() => setSelected(row)}>Select</button></td></tr>)}
      </Table> : <Empty>No active reservations are available for allocation.</Empty>}
      <Pagination data={rows.value} onPage={setPage} />
    </>}
    {selected && <form key={selected.id} className="form-layout" onSubmit={allocate}>
      {error && <Feedback error={error} />}
      <p>{selected.sku} · Reservation #{selected.id}</p>
      <label className="field"><span>Allocation quantity</span><input type="number" name="quantity"
        min={selected.unit === 'each' ? 1 : 0.001} step={selected.unit === 'each' ? 1 : 0.001}
        max={selected.quantity} defaultValue={selected.quantity} required /></label>
      <div className="actions end"><button className="button primary" disabled={saving}>{saving ? 'Saving…' : 'Save allocation'}</button></div>
    </form>}
  </section>;
}

function DispatchForm({ base, projectId, site, picks, onClose }: {
  base: string; projectId: string; site: string; picks: Allocation[]; onClose: () => void;
}) {
  const navigate = useNavigate();
  const token = useContext(AccessContext);
  const [error, setError] = useState<Error>();
  const [saving, setSaving] = useState(false);
  const attempt = useRef<{ body: string; key: string } | null>(null);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const body = JSON.stringify({
      reference: data.get('reference'), remarks: data.get('remarks'),
      items: picks.map((pick) => ({ allocationId: pick.id, quantity: String(data.get('quantity-' + pick.id)) })),
    });
    if (attempt.current?.body !== body) attempt.current = { body, key: crypto.randomUUID() };
    setSaving(true);
    setError(undefined);
    try {
      const result = await request<Details>(base + '/dispatches', token, {
        method: 'POST', headers: { 'Idempotency-Key': attempt.current.key }, body,
      });
      navigate(queryPath('/projects/' + projectId + '/dispatches', { dispatch: result.dispatch.id }));
    } catch (failure) { setError(failure as Error); }
    finally { setSaving(false); }
  }

  return <section className="panel info-panel">
    <h2>Record dispatch</h2>
    <p>{picks[0].warehouse} → {site}</p>
    <form className="transfer-action-form" onSubmit={submit}>
      {error && <Feedback error={error} />}
      <div className="form-grid">
        <label className="field"><span>Dispatch reference</span><input name="reference" required maxLength={120} /></label>
        <label className="field"><span>Remarks</span><input name="remarks" maxLength={500} /></label>
      </div>
      <Table label="Dispatch items" headers={['Material', 'Bin', 'Allocated remaining', 'Ship quantity']}>
        {picks.map((row) => <tr key={row.id}><td>{row.sku}<small>{row.material}</small></td><td>{row.bin}</td>
          <td>{quantity(row.remaining)} {row.unit}</td><td><input type="number" name={'quantity-' + row.id} required
            aria-label={'Ship quantity for allocation ' + row.id} min={row.unit === 'each' ? 1 : 0.001}
            step={row.unit === 'each' ? 1 : 0.001} max={row.remaining} defaultValue={row.remaining} /></td></tr>)}
      </Table>
      <div className="actions end">
        <button className="button" type="button" disabled={saving} onClick={onClose}>Cancel</button>
        <button className="button primary" disabled={saving}>{saving ? 'Recording…' : 'Confirm dispatch'}</button>
      </div>
    </form>
  </section>;
}

export function ProjectDispatches() {
  const { id } = useParams();
  const [params, setParams] = useSearchParams();
  const [page, setPage] = useState(0);
  const base = '/api/projects/' + id;
  const project = useResource<{ name: string }>(base);
  const list = useResource<Page<Dispatch>>(queryPath(base + '/dispatches', { page }));
  const selected = params.get('dispatch');
  const detail = useResource<Details>(selected ? base + '/dispatches/' + selected : null);
  if (project.error) return <Feedback error={project.error} retry={project.reload} />;
  if (!project.value) return <Loading />;
  return <>
    <BackLink to={'/projects/' + id}>Project details</BackLink>
    <PageHeading title="Dispatches" description={project.value.name}
      action={<Link className="button" to={'/projects/' + id + '/allocations'}>Material allocations</Link>} />
    {detail.error && <Feedback error={detail.error} retry={detail.reload} />}
    {detail.loading && <Loading />}
    {detail.value && <section className="panel info-panel">
      <div className="panel-title"><h2>Dispatch PD-{detail.value.dispatch.id}</h2>
        <button className="button" type="button" onClick={() => setParams({})}>Close details</button></div>
      <dl className="site-fields">
        <div><dt>Warehouse</dt><dd>{detail.value.dispatch.warehouse}</dd></div>
        <div><dt>Destination</dt><dd>{detail.value.dispatch.destination}</dd></div>
        <div><dt>Reference</dt><dd>{detail.value.dispatch.reference}</dd></div>
        <div><dt>Recorded by</dt><dd>{detail.value.dispatch.actor}</dd></div>
        {detail.value.dispatch.remarks && <div><dt>Remarks</dt><dd>{detail.value.dispatch.remarks}</dd></div>}
      </dl>
      <Table label="Dispatched materials" headers={['Material', 'Source bin', 'Quantity']}>{detail.value.items.map((item) =>
        <tr key={item.allocationId}><td>{item.sku}<small>{item.material}</small></td><td>{item.bin}</td>
          <td>{quantity(item.quantity)} {item.unit}</td></tr>)}</Table>
    </section>}
    <section className="panel">
      <div className="panel-header"><h2>Dispatch history</h2></div>
      {list.loading && <Loading />}
      {list.error && <Feedback error={list.error} retry={list.reload} />}
      {list.value && <>
        {list.value.items.length ? <Table label="Dispatch history" headers={['Dispatch', 'Reference', 'Warehouse', 'Destination', 'Date']}>
          {list.value.items.map((row) => <tr key={row.id}>
            <td><Link className="cell-link" to={queryPath('/projects/' + id + '/dispatches', { dispatch: row.id })}>PD-{row.id}</Link></td>
            <td>{row.reference}</td><td>{row.warehouse}</td><td>{row.destination}</td><td>{timestamp(row.dispatchedAt)}</td>
          </tr>)}
        </Table> : <Empty>No dispatches have been recorded.</Empty>}
        <Pagination data={list.value} onPage={setPage} />
      </>}
    </section>
  </>;
}
