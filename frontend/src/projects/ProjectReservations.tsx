import { useContext, useRef, useState, type FormEvent } from 'react';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import { AccessContext, type Page, quantity, queryPath, request, timestamp, useResource } from '../warehouse/api';
import { BackLink, Empty, Feedback, Loading, PageHeading, Pagination, SearchField, Table } from '../warehouse/ui';

type Options = { canReserve: boolean; canRelease: boolean; defaultExpirySeconds: number };
type Line = { id: number; sku: string; material: string; unit: string; shortage: number };
type Position = { id: number; warehouse: string; bin: string; available: number };
const states = { ACTIVE: 'Active', RELEASED: 'Released', EXPIRED: 'Expired', CANCELLED: 'Cancelled', CONSUMED: 'Consumed' } as const;
type State = keyof typeof states;
type Reservation = {
  id: number; bomId: number; sku: string; unit: string; warehouse: string; bin: string; quantity: number;
  status: State; owner: string; expiresAt: string; version: number;
};
type Event = { id: number; action: string; actor: string; previousQuantity: number; activeQuantity: number;
  previousExpiry: string | null; expiresAt: string; occurredAt: string };

export default function ProjectReservations() {
  const { id } = useParams();
  const [query] = useSearchParams();
  const line = Number(query.get('bomItemId'));
  return <ReservationPage key={id + ':' + line} projectId={id!} lineId={Number.isSafeInteger(line) && line > 0 ? line : undefined} />;
}

function ReservationPage({ projectId, lineId }: { projectId: string; lineId?: number }) {
  const projectPath = '/api/projects/' + projectId;
  const base = projectPath + '/reservations';
  const project = useResource<{ name: string }>(projectPath);
  const options = useResource<Options>(base + '/options');
  const linkedLine = useResource<Line>(lineId ? projectPath + '/bom/' + lineId : null);
  const [status, setStatus] = useState('');
  const [page, setPage] = useState(0);
  const [history, setHistory] = useState<Reservation>();
  const [editor, setEditor] = useState<Reservation | 'new'>();
  const [notice, setNotice] = useState('');
  const rows = useResource<Page<Reservation>>(queryPath(base, { page, status, bomItemId: lineId }));
  const token = useContext(AccessContext);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<Error>();
  const releaseAttempt = useRef<{ id: number; version: number; key: string } | null>(null);

  function refresh(message: string) {
    setNotice(message);
    rows.reload();
    linkedLine.reload();
    setHistory(undefined);
  }

  async function release(row: Reservation) {
    if (!window.confirm('Release ' + quantity(row.quantity) + ' ' + row.unit + ' of ' + row.sku + '?')) return;
    setPending(true);
    setError(undefined);
    setNotice('');
    if (releaseAttempt.current?.id !== row.id || releaseAttempt.current.version !== row.version) {
      releaseAttempt.current = { id: row.id, version: row.version, key: crypto.randomUUID() };
    }
    try {
      await request<Reservation>(base + '/' + row.id + '/release', token, {
        method: 'POST', headers: { 'Idempotency-Key': releaseAttempt.current.key }, body: JSON.stringify({ version: row.version }),
      });
      releaseAttempt.current = null;
      if (editor !== 'new' && editor?.id === row.id) setEditor(undefined);
      if (status && rows.value?.items.length === 1 && page > 0) setPage(page - 1);
      refresh('Reservation released.');
    } catch (failure) { setError(failure as Error); }
    finally { setPending(false); }
  }

  if (project.error) return <Feedback error={project.error} retry={project.reload} />;
  if (options.error) return <Feedback error={options.error} retry={options.reload} />;
  if (!project.value || !options.value) return <Loading />;
  const { canReserve, canRelease, defaultExpirySeconds } = options.value;

  return <>
    <BackLink to={'/projects/' + projectId}>Project details</BackLink>
    <PageHeading title="Stock reservations" description={project.value.name} action={<div className="actions">
      <Link className="button" to={'/projects/' + projectId + '/bom'}>Bill of materials</Link>
      <Link className="button" to={'/projects/' + projectId + '/allocations'}>Material allocations</Link>
      {canReserve && <button className="button primary" type="button" onClick={() => setEditor('new')}>Reserve stock</button>}
    </div>} />
    {lineId && <p>{linkedLine.value ? 'Showing reservations for ' + linkedLine.value.sku + '. ' : 'Showing reservations for the selected BOM item. '}<Link className="cell-link" to={'/projects/' + projectId + '/reservations'}>Show all items</Link></p>}
    {error && <Feedback error={error} />}
    {notice && <p role="status">{notice}</p>}
    {editor && <ReservationEditor key={editor === 'new' ? 'new' : editor.id + '-' + editor.version}
      base={base} projectPath={projectPath} initialLine={linkedLine.value} defaultExpirySeconds={defaultExpirySeconds}
      reservation={editor === 'new' ? undefined : editor} onCancel={() => setEditor(undefined)} onSave={() => {
        setEditor(undefined);
        refresh('Reservation saved.');
      }} />}
    <section className="panel">
      <div className="panel-header"><h2>Reservations</h2>
        <select aria-label="Filter reservation status" value={status} onChange={(e) => { setStatus(e.target.value); setPage(0); }}>
          <option value="">All statuses</option>
          {Object.entries(states).map(([key, value]) => <option key={key} value={key}>{value}</option>)}
        </select>
      </div>
      {rows.error && <Feedback error={rows.error} retry={rows.reload} />}
      {rows.loading && <Loading />}
      {rows.value && <>
        {rows.value.items.length ? <Table label="Stock reservations" headers={['Material', 'Warehouse / bin', 'Quantity', 'Owner', 'Expires', 'Status', 'Actions']}>
          {rows.value.items.map((row) => <tr key={row.id}>
            <td>{row.sku}<small>Reservation #{row.id}</small></td><td>{row.warehouse}<small>{row.bin}</small></td>
            <td>{quantity(row.quantity)} {row.unit}</td><td>{row.owner}</td><td>{timestamp(row.expiresAt)}</td><td>{states[row.status]}</td>
            <td><div className="actions">
              <button className="button" type="button" onClick={() => setHistory(row)}>History</button>
              {row.status === 'ACTIVE' && canReserve && new Date(row.expiresAt).getTime() > Date.now()
                && <button className="button" type="button" onClick={() => setEditor(row)}>Edit</button>}
              {row.status === 'ACTIVE' && canRelease
                && <button className="button danger" type="button" disabled={pending} onClick={() => release(row)}>Release</button>}
            </div></td>
          </tr>)}
        </Table> : <Empty>No reservations appear in this view.</Empty>}
        <Pagination data={rows.value} onPage={setPage} />
      </>}
    </section>
    {history && <ReservationHistory key={history.id} base={base} reservation={history} onClose={() => setHistory(undefined)} />}
  </>;
}

function ReservationEditor({ base, projectPath, initialLine, reservation, defaultExpirySeconds, onCancel, onSave }: {
  base: string; projectPath: string; initialLine?: Line; reservation?: Reservation; defaultExpirySeconds: number;
  onCancel: () => void; onSave: () => void;
}) {
  const token = useContext(AccessContext);
  const [line, setLine] = useState<Line | undefined>(initialLine);
  const [position, setPosition] = useState<Position>();
  const [search, setSearch] = useState('');
  const [page, setPage] = useState(0);
  const [stockSearch, setStockSearch] = useState('');
  const materials = useResource<Page<Line>>(reservation || initialLine ? null : queryPath(projectPath + '/bom', { search, page, shortages: true }));
  const positions = useResource<Position[]>(!reservation && line ? queryPath(base + '/positions', { bomItemId: line.id, search: stockSearch }) : null);
  const [error, setError] = useState<Error>();
  const [saving, setSaving] = useState(false);
  const attempt = useRef<{ body: string; key: string } | null>(null);

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!reservation && (!line || !position)) return;
    const data = new FormData(event.currentTarget);
    const expiry = String(data.get('expiry') ?? '');
    const terms = { quantity: String(data.get('quantity')), expiresAt: expiry ? new Date(expiry).toISOString() : null };
    const body = JSON.stringify(reservation ? { ...terms, version: reservation.version } :
      { ...terms, bomItemId: line!.id, positionId: position!.id });
    if (attempt.current?.body !== body) attempt.current = { body, key: crypto.randomUUID() };
    setSaving(true);
    setError(undefined);
    try {
      await request<Reservation>(reservation ? base + '/' + reservation.id : base, token, {
        method: reservation ? 'PUT' : 'POST', headers: { 'Idempotency-Key': attempt.current.key }, body,
      });
      onSave();
    } catch (failure) { setError(failure as Error); }
    finally { setSaving(false); }
  }

  const unit = reservation?.unit ?? line?.unit;
  return <section className="panel info-panel">
    <h2>{reservation ? 'Edit reservation' : 'Reserve project stock'}</h2>
    {error && <Feedback error={error} />}
    {!reservation && !initialLine && <>
      <SearchField label="Find BOM material" value={search} onChange={(v) => { setSearch(v); setPage(0); }} />
      {materials.loading && <Loading />}
      {materials.error && <Feedback error={materials.error} retry={materials.reload} />}
      {materials.value && <>
        {materials.value.items.length ? <Table label="BOM items with shortages" headers={['Material', 'Unreserved', 'Action']}>
          {materials.value.items.map((entry) => <tr key={entry.id}><td>{entry.sku}<small>{entry.material}</small></td>
            <td>{quantity(entry.shortage)} {entry.unit}</td>
            <td><button className="button" type="button" aria-pressed={line?.id === entry.id} aria-label={'Select ' + entry.sku}
              onClick={() => { setLine(entry); setPosition(undefined); setStockSearch(''); }}>Select</button></td></tr>)}
        </Table> : <Empty>No BOM items with shortages match the search.</Empty>}
        <Pagination data={materials.value} onPage={setPage} />
      </>}
    </>}
    {!reservation && line && <>
      <h3>{line.sku} · {quantity(line.shortage)} {line.unit} unreserved</h3>
      <SearchField label="Find warehouse or bin" value={stockSearch} onChange={setStockSearch} />
      {positions.loading && <Loading />}
      {positions.error && <Feedback error={positions.error} retry={positions.reload} />}
      {positions.value && (positions.value.length ? <Table label="Available stock positions" headers={['Warehouse', 'Bin', 'Available', 'Action']}>
        {positions.value.map((entry) => <tr key={entry.id}><td>{entry.warehouse}</td><td>{entry.bin}</td>
          <td>{quantity(entry.available)} {unit}</td><td><button className="button" type="button" aria-pressed={position?.id === entry.id}
            aria-label={'Select ' + entry.warehouse + ' ' + entry.bin} onClick={() => setPosition(entry)}>Select</button></td></tr>)}
      </Table> : <Empty>No available stock matches the search.</Empty>)}
    </>}
    <form className="form-layout" onSubmit={save}>
      {(position || reservation) && <p>{reservation?.warehouse ?? position?.warehouse} · {reservation?.bin ?? position?.bin}</p>}
      <div className="form-grid">
        <label className="field"><span>Reservation quantity{unit ? ' (' + unit + ')' : ''}</span>
          <input type="number" name="quantity" min={unit === 'each' ? 1 : 0.001} step={unit === 'each' ? 1 : 0.001}
            max={!reservation && line && position ? Math.min(line.shortage, position.available) : '9999999999999.999'}
            required defaultValue={reservation?.quantity} /></label>
        <label className="field"><span>{reservation ? 'New expiry (optional)' : 'Expiry (optional)'}</span>
          <input type="datetime-local" name="expiry" />
          <small>{reservation ? 'Current expiry ' + timestamp(reservation.expiresAt) :
            'Default duration ' + quantity(defaultExpirySeconds / 3600) + ' hours'}</small></label>
      </div>
      <div className="actions end"><button className="button" type="button" onClick={onCancel}>Cancel</button>
        <button className="button primary" disabled={saving || (!reservation && (!line || !position || !line.shortage))}>
          {saving ? 'Saving…' : 'Save reservation'}</button></div>
    </form>
  </section>;
}

function ReservationHistory({ base, reservation, onClose }: { base: string; reservation: Reservation; onClose: () => void }) {
  const [page, setPage] = useState(0);
  const history = useResource<Page<Event>>(queryPath(base + '/' + reservation.id + '/history', { page }));
  return <section className="panel">
    <div className="panel-header"><h2>Reservation #{reservation.id} history</h2><button className="button" type="button" onClick={onClose}>Close</button></div>
    {history.error && <Feedback error={history.error} retry={history.reload} />}
    {history.loading && <Loading />}
    {history.value && <>
      <Table label="Reservation history" headers={['Time', 'Action', 'Actor', 'Quantity', 'Expiry']}>{history.value.items.map((event) =>
        <tr key={event.id}><td>{timestamp(event.occurredAt)}</td><td>{event.action}</td><td>{event.actor}</td>
          <td>{quantity(event.previousQuantity)} → {quantity(event.activeQuantity)} {reservation.unit}</td>
          <td>{event.previousExpiry && event.previousExpiry !== event.expiresAt
            ? timestamp(event.previousExpiry) + ' → ' : ''}{timestamp(event.expiresAt)}</td></tr>)}</Table>
      <Pagination data={history.value} onPage={setPage} />
    </>}
  </section>;
}
