import { useContext, useState, type FormEvent } from 'react';
import { Link, useParams } from 'react-router-dom';
import { AccessContext, apiResponse, type Page, quantity, queryPath, request, timestamp, useResource } from '../warehouse/api';
import { BackLink, Empty, Feedback, Loading, PageHeading, Pagination, SearchField, Table } from '../warehouse/ui';

type Material = {
  variantId: number; productId: number; sku: string; material: string; category: string; unit: string; specifications: string | null;
};
type Site = { id: number; code: string; name: string };
type Options = { canEdit: boolean; canTransfer: boolean; warehouses: Site[] };
type Line = Material & {
  id: number; requiredQuantity: number; reservedQuantity: number; dispatchedQuantity: number; shortage: number; readinessWeight: number;
  preferredWarehouseId: number | null; requiredBy: string; critical: boolean; remarks: string | null; version: number;
};
type Revision = { id: number; sku: string; action: string; actor: string; before: Line | null; after: Line | null; occurredAt: string };
type Stock = { warehouses: (Site & { available: number })[]; alternatives: Material[] };

export default function ProjectBom() {
  const { id } = useParams();
  return <BomPage key={id} projectId={id!} />;
}

function BomPage({ projectId }: { projectId: string }) {
  const base = '/api/projects/' + projectId + '/bom';
  const project = useResource<{ name: string; code: string; deadline: string }>('/api/projects/' + projectId);
  const options = useResource<Options>(base + '/options');
  const token = useContext(AccessContext);
  const [page, setPage] = useState(0);
  const [search, setSearch] = useState('');
  const [shortages, setShortages] = useState(false);
  const [editor, setEditor] = useState<'new' | Line>();
  const [stockLine, setStockLine] = useState<Line>();
  const [showHistory, setShowHistory] = useState(false);
  const [historyPage, setHistoryPage] = useState(0);
  const [error, setError] = useState<Error>();
  const [message, setMessage] = useState('');
  const [working, setWorking] = useState(false);
  const rows = useResource<Page<Line>>(queryPath(base, { search, shortages, page }));
  const history = useResource<Page<Revision>>(showHistory ? queryPath(base + '/revisions', { page: historyPage }) : null);

  function refresh(message: string) {
    setMessage(message);
    rows.reload();
    history.reload();
  }

  function download(blob: Blob, name: string) {
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = name;
    link.click();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  }

  async function exportCsv() {
    setError(undefined);
    setWorking(true);
    try {
      const response = await apiResponse(queryPath(base + '/export', { shortages }), token);
      download(await response.blob(), 'project-' + projectId + (shortages ? '-shortages.csv' : '-bom.csv'));
    } catch (failure) { setError(failure as Error); }
    finally { setWorking(false); }
  }

  async function importCsv(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const file = new FormData(form).get('csv');
    if (!(file instanceof File) || !file.size) return;
    setMessage('');
    setError(undefined);
    setWorking(true);
    try {
      const response = await request<{ added: number }>(base + '/import', token, {
        method: 'POST', headers: { 'Content-Type': 'text/csv' }, body: file,
      });
      form.reset();
      setPage(0);
      refresh('Imported ' + response.added + (response.added === 1 ? ' BOM item.' : ' BOM items.'));
    } catch (failure) { setError(failure as Error); }
    finally { setWorking(false); }
  }

  async function remove(line: Line) {
    if (!window.confirm('Remove ' + line.sku + ' from this bill of materials?')) return;
    setMessage('');
    setError(undefined);
    setWorking(true);
    try {
      await apiResponse(queryPath(base + '/' + line.id, { version: line.version }), token, { method: 'DELETE' });
      if (rows.value?.items.length === 1 && page > 0) setPage(page - 1);
      if (editor !== 'new' && editor?.id === line.id) setEditor(undefined);
      if (stockLine?.id === line.id) setStockLine(undefined);
      refresh('Removed ' + line.sku + '.');
    } catch (failure) { setError(failure as Error); }
    finally { setWorking(false); }
  }

  if (project.error) return <Feedback error={project.error} retry={project.reload} />;
  if (options.error) return <Feedback error={options.error} retry={options.reload} />;
  if (!project.value || !options.value) return <Loading />;
  const canEdit = options.value.canEdit;
  const sites = options.value.warehouses;
  const nameFor = (id: number | null) => id ? sites.find((site) => site.id === id)?.name ?? 'Outside current warehouse view' : 'Any warehouse';

  return <>
    <BackLink to={'/projects/' + projectId}>Project details</BackLink>
    <PageHeading title="Bill of materials" description={project.value.name}
      action={<div className="actions">
        <Link className="button" to={'/projects/' + projectId + '/reservations'}>Stock reservations</Link>
        <button className="button" type="button" onClick={exportCsv} disabled={working}>{shortages ? 'Export shortages CSV' : 'Export BOM CSV'}</button>
        {canEdit && <button className="button primary" type="button" onClick={() => setEditor('new')}>Add material</button>}
      </div>} />
    {error && <Feedback error={error} />}
    {message && <p role="status">{message}</p>}
    {editor && <BomEditor key={editor === 'new' ? 'new' : editor.id + '-' + editor.version}
      base={base} line={editor === 'new' ? undefined : editor} sites={sites} deadline={project.value.deadline}
      onCancel={() => setEditor(undefined)} onSave={() => {
        setEditor(undefined);
        refresh('BOM item saved.');
      }} />}
    {canEdit && <details className="panel info-panel">
      <summary>Import BOM CSV</summary>
      <form className="actions transfer-actions" onSubmit={importCsv}>
        <label className="field"><span>CSV file</span><input type="file" name="csv" accept=".csv,text/csv" required /></label>
        <button className="button" type="button" onClick={() => download(
          new Blob(['sku,required,warehouse_code,required_by,critical,remarks\r\n'], { type: 'text/csv;charset=utf-8' }),
          'bom-import-template.csv')}>Download import template</button>
        <button className="button primary" disabled={working}>Import rows</button>
      </form>
    </details>}
    <section className="panel">
      <div className="panel-header"><h2>Material requirements</h2><div className="filters">
        <SearchField label="Search BOM items" value={search} onChange={(v) => { setSearch(v); setPage(0); }} />
        <label className="checkbox"><input type="checkbox" checked={shortages} onChange={(e) => { setShortages(e.target.checked); setPage(0); }} />Shortages only</label>
      </div></div>
      {rows.error && <Feedback error={rows.error} retry={rows.reload} />}
      {rows.loading && <Loading />}
      {rows.value && <>
        {rows.value.items.length ? <Table label="Material requirements"
          headers={['Material', 'Required', 'Reserved', 'Dispatched', 'Shortage', 'Preferred warehouse', 'Required by', 'Actions']}>
          {rows.value.items.map((line) => <tr key={line.id}>
            <td><strong>{line.material}</strong><small>{line.sku} · {line.category}</small>{line.critical && <small>Critical</small>}</td>
            <td>{quantity(line.requiredQuantity)} {line.unit}</td><td>{quantity(line.reservedQuantity)}</td>
            <td>{quantity(line.dispatchedQuantity)}</td><td>{quantity(line.shortage)}</td>
            <td>{nameFor(line.preferredWarehouseId)}</td><td>{line.requiredBy}</td><td><div className="actions">
              <button className="button" type="button" onClick={() => setStockLine(line)}>View stock</button>
              <Link className="button" to={'/projects/' + projectId + '/bom/' + line.id + '/recommendations'}>Recommendations</Link>
              <Link className="button" to={queryPath('/projects/' + projectId + '/reservations', { bomItemId: line.id })}>Reservations</Link>
              {canEdit && <><button className="button" type="button" onClick={() => setEditor(line)}>Edit</button>
                <button className="button danger" type="button" disabled={working} onClick={() => remove(line)}>Remove</button></>}
            </div></td>
          </tr>)}
        </Table> : <Empty>No BOM items match this view.</Empty>}
        <Pagination data={rows.value} onPage={setPage} />
      </>}
    </section>
    {stockLine && <MaterialStock key={stockLine.id} line={stockLine} base={base}
      canTransfer={options.value.canTransfer && sites.some((site) => site.id === stockLine.preferredWarehouseId)}
      projectCode={project.value.code} onClose={() => setStockLine(undefined)} />}
    <section className="panel">
      <div className="panel-header"><h2>Revision history</h2><button type="button" className="button"
        aria-expanded={showHistory} onClick={() => setShowHistory(!showHistory)}>{showHistory ? 'Hide revisions' : 'Show revisions'}</button></div>
      {showHistory && history.loading && <Loading />}
      {showHistory && history.error && <Feedback error={history.error} retry={history.reload} />}
      {showHistory && history.value && <>
        {history.value.items.length ? <Table label="BOM revisions" headers={['Date', 'SKU', 'Action', 'Actor', 'Changes']}>
          {history.value.items.map((entry) => <tr key={entry.id}>
            <td>{timestamp(entry.occurredAt)}</td><td>{entry.sku}</td><td>{entry.action}</td><td>{entry.actor}</td>
            <td><details><summary>View revision</summary>
              {([['Before', entry.before], ['After', entry.after]] as const).map(([label, value]) => value && <div key={label}>
                <strong>{label}</strong><small>{quantity(value.requiredQuantity)} {value.unit} · {value.requiredBy} · {value.critical ? 'Critical' : 'Standard'} · Weight {quantity(value.readinessWeight ?? 1)}</small>
                <small>{nameFor(value.preferredWarehouseId)}{value.remarks && ' · ' + value.remarks}</small>
              </div>)}
            </details></td>
          </tr>)}
        </Table> : <Empty>There are no saved revisions.</Empty>}
        <Pagination data={history.value} onPage={setHistoryPage} />
      </>}
    </section>
  </>;
}

function MaterialStock({ line, base, canTransfer, projectCode, onClose }: {
  line: Line; base: string; canTransfer: boolean; projectCode: string; onClose: () => void;
}) {
  const stock = useResource<Stock>(base + '/' + line.id + '/stock');
  const available = stock.value?.warehouses.reduce((total, site) => total + site.available, 0) ?? 0;
  const canSourceElsewhere = stock.value?.warehouses.some((site) => site.id !== line.preferredWarehouseId && site.available > 0);
  return <section className="panel info-panel">
    <div className="panel-title"><h2>{line.sku} stock and specifications</h2><button type="button" className="button" onClick={onClose}>Close</button></div>
    <dl className="site-fields">
      <div><dt>Product ID</dt><dd>{line.productId}</dd></div>
      <div><dt>Specifications</dt><dd>{line.specifications ?? 'Unavailable'}</dd></div>
      {line.remarks && <div><dt>Remarks</dt><dd>{line.remarks}</dd></div>}
    </dl>
    {stock.error && <Feedback error={stock.error} retry={stock.reload} />}
    {stock.loading && <Loading />}
    {stock.value && <>
      {stock.value.warehouses.length ? <>
        <p>Visible stock {quantity(available)} {line.unit} · Remaining after visible stock {quantity(Math.max(0, line.shortage - available))} {line.unit}</p>
        <Table label="Stock by warehouse" headers={['Warehouse', 'Available']}>{stock.value.warehouses.map((site) =>
          <tr key={site.id}><td>{site.code} · {site.name}</td><td>{quantity(site.available)} {line.unit}</td></tr>)}</Table>
      </> : <Empty>Warehouse stock is unavailable within your access scope.</Empty>}
      {canTransfer && canSourceElsewhere && <Link className="button" to={queryPath('/transfers/new', {
        sku: line.sku, destination: line.preferredWarehouseId ?? undefined, reason: 'Project ' + projectCode + ' · ' + line.sku,
      })}>Request stock transfer</Link>}
      <h3>Catalog alternatives</h3>
      {stock.value.alternatives.length ? <><p>Candidates pass the catalog specification checks. Substitutions require engineering review.</p>
        <ul>{stock.value.alternatives.map((item) =>
          <li key={item.variantId}><strong>{item.sku}</strong> · {item.material} · {item.specifications}</li>)}</ul>
      </> : <Empty>No alternatives match the catalog compatibility profile.</Empty>}
    </>}
  </section>;
}

function BomEditor({ base, line, sites, deadline, onCancel, onSave }: {
  base: string; line?: Line; sites: Site[]; deadline: string; onCancel: () => void; onSave: () => void;
}) {
  const token = useContext(AccessContext);
  const [search, setSearch] = useState('');
  const [page, setPage] = useState(0);
  const [material, setMaterial] = useState<Material | undefined>(line);
  const choices = useResource<Page<Material>>(line ? null : queryPath(base + '/materials', { search, page, size: 10 }));
  const [error, setError] = useState<Error>();
  const [saving, setSaving] = useState(false);

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!material) return;
    const data = new FormData(event.currentTarget);
    setError(undefined);
    setSaving(true);
    try {
      await request<Line>(line ? base + '/' + line.id : base, token, {
        method: line ? 'PUT' : 'POST',
        body: JSON.stringify({
          variantId: material.variantId, required: String(data.get('required')),
          preferredWarehouseId: Number(data.get('preferredWarehouseId')) || null,
          requiredBy: data.get('requiredBy'), readinessWeight: String(data.get('readinessWeight')), critical: data.has('critical'), remarks: data.get('remarks'), version: line?.version,
        }),
      });
      onSave();
    } catch (failure) { setError(failure as Error); }
    finally { setSaving(false); }
  }

  return <section className="panel info-panel">
    <h2>{line ? 'Edit material' : 'Add material'}</h2>
    {error && <Feedback error={error} />}
    {!line && <>
      <SearchField label="Search catalog" value={search} onChange={(v) => { setSearch(v); setPage(0); }} />
      {choices.loading && <Loading />}
      {choices.error && <Feedback error={choices.error} retry={choices.reload} />}
      {choices.value && <>
        {choices.value.items.length ? <Table label="Catalog materials" headers={['SKU', 'Material', 'Unit', 'Action']}>
          {choices.value.items.map((item) => <tr key={item.variantId}><td>{item.sku}</td><td>{item.material}</td><td>{item.unit}</td>
            <td><button className="button" type="button" aria-pressed={material?.variantId === item.variantId}
              aria-label={'Select ' + item.sku} onClick={() => setMaterial(item)}>Select</button></td></tr>)}
        </Table> : <Empty>No matching catalog materials.</Empty>}
        <Pagination data={choices.value} onPage={setPage} />
      </>}
    </>}
    <form className="form-layout" onSubmit={save}>
      {material && <p><strong>{material.sku}</strong> · {material.material}</p>}
      <div className="form-grid">
        <label className="field"><span>Required quantity</span><input name="required" type="number" required
          min={material?.unit === 'each' ? 1 : 0.001} step={material?.unit === 'each' ? 1 : 0.001}
          max="9999999999999.999" defaultValue={line?.requiredQuantity} /></label>
        <label className="field"><span>Required by</span><input name="requiredBy" type="date" required defaultValue={line?.requiredBy ?? deadline} /></label>
        <label className="field"><span>Preferred warehouse</span><select name="preferredWarehouseId" defaultValue={line?.preferredWarehouseId ?? ''}>
          <option value="">Any warehouse</option>
          {line?.preferredWarehouseId && !sites.some((site) => site.id === line.preferredWarehouseId) &&
            <option value={line.preferredWarehouseId}>Current warehouse</option>}
          {sites.map((site) => <option key={site.id} value={site.id}>{site.code} · {site.name}</option>)}
        </select></label>
        <label className="field"><span>Readiness weight</span><input name="readinessWeight" type="number"
          required step="0.001" min="0.001" max="99999.999" defaultValue={line?.readinessWeight ?? 1} /></label>
        <label className="checkbox"><input type="checkbox" name="critical" defaultChecked={line?.critical} />Critical material</label>
        <label className="field full"><span>Remarks</span><input name="remarks" maxLength={500} defaultValue={line?.remarks ?? ''} /></label>
      </div>
      <div className="actions end"><button className="button" type="button" onClick={onCancel}>Cancel</button>
        <button className="button primary" disabled={saving || !material}>{saving ? 'Saving…' : 'Save material'}</button></div>
    </form>
  </section>;
}
