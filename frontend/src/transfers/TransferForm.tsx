import { useContext, useState, type FormEvent } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import {
  AccessContext, type Page, type StockPosition, type StorageLocation, type Warehouse,
  quantity, queryPath, request, useResource, warehouseApi,
} from '../warehouse/api';
import { BackLink, Empty, Feedback, Loading, PageHeading, Pagination, SearchField, Table } from '../warehouse/ui';
import { type TransferDetail, transferApi } from './api';

type DraftItem = { stock: StockPosition; requested: string };

export default function TransferForm() {
  const token = useContext(AccessContext);
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const suggestedSku = (params.get('sku') ?? '').slice(0, 64);
  const suggestedDestinationId = params.get('destination');
  const suggestedDestination = useResource<Warehouse>(suggestedDestinationId && /^[1-9][0-9]*$/.test(suggestedDestinationId)
    ? warehouseApi + '/' + suggestedDestinationId : null);
  const capabilities = useResource<{ canCreate: boolean }>(transferApi + '/capabilities');
  const [siteSearch, setSiteSearch] = useState('');
  const sites = useResource<Page<Warehouse>>(queryPath(warehouseApi, { active: true, size: 100, search: siteSearch }));
  const [source, setSource] = useState<Warehouse>();
  const [chosenDestination, setDestination] = useState<Warehouse | null>();
  const destination = chosenDestination === undefined && suggestedDestination.value?.active && suggestedDestination.value.id !== source?.id
    ? suggestedDestination.value : chosenDestination ?? undefined;
  const [bin, setBin] = useState('');
  const [search, setSearch] = useState(suggestedSku);
  const [page, setPage] = useState(0);
  const [items, setItems] = useState<DraftItem[]>([]);
  const [error, setError] = useState<Error>();
  const [saving, setSaving] = useState(false);
  const positions = useResource<Page<StockPosition>>(source ? queryPath(warehouseApi + '/' + source.id + '/inventory',
    { search, page, size: 10 }) : null);
  const bins = useResource<StorageLocation[]>(destination ? warehouseApi + '/' + destination.id + '/locations' : null);

  function selectSite(value: string, current: Warehouse | undefined, excluded: Warehouse | undefined) {
    return [current, ...(sites.value?.items ?? [])].find((site) => site && site.id !== excluded?.id && site.id === Number(value));
  }

  function siteOptions(current?: Warehouse, excluded?: Warehouse) {
    return Array.from(new Map([current, ...(sites.value?.items ?? [])]
      .filter((site): site is Warehouse => !!site && site.id !== excluded?.id).map((site) => [site.id, site])).values())
      .map((site) => <option key={site.id} value={site.id}>{site.name} · {site.code}</option>);
  }

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!source || !destination || !bin || !items.length) return;
    const data = new FormData(event.currentTarget);
    setError(undefined);
    setSaving(true);
    try {
      const detail = await request<TransferDetail>(transferApi, token, { method: 'POST', body: JSON.stringify({
        sourceId: source.id, destinationId: destination.id, destinationBinId: Number(bin), reason: String(data.get('reason')).trim(),
        items: items.map((item) => ({ positionId: item.stock.id, quantity: Number(item.requested) })),
      }) });
      navigate('/transfers/' + detail.transfer.id);
    } catch (failure) {
      setError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  if (capabilities.error) return <Feedback error={capabilities.error} retry={capabilities.reload} />;
  if (!capabilities.value) return <Loading />;
  if (!capabilities.value.canCreate) return <Feedback error={new Error('Your account cannot create transfers.')} />;

  return <>
    <BackLink to="/transfers">Stock transfers</BackLink>
    <PageHeading title="New transfer" />
    <form className="form-layout transfer-form" onSubmit={save}>
      {error && <Feedback error={error} />}
      <fieldset className="panel form-panel"><legend>Route and reason</legend>
        <div className="form-grid">
          <SearchField label="Filter warehouse choices" value={siteSearch} onChange={setSiteSearch} />
          {sites.error && <Feedback error={sites.error} retry={sites.reload} />}
          <label className="field"><span>Source warehouse</span>
            <select required value={source?.id ?? ''} onChange={(event) => {
              setSource(selectSite(event.target.value, source, destination)); setItems([]); setPage(0); setSearch(suggestedSku);
            }}>
              <option value="">Choose a source</option>{siteOptions(source, destination)}
            </select>
          </label>
          <label className="field"><span>Destination warehouse</span>
            <select required value={destination?.id ?? ''} onChange={(event) => {
              setDestination(selectSite(event.target.value, destination, source) ?? null); setBin('');
            }}>
              <option value="">Choose a destination</option>{siteOptions(destination, source)}
            </select>
          </label>
          <label className="field"><span>Destination bin</span>
            <select required value={bin} onChange={(event) => setBin(event.target.value)} disabled={!bins.value}>
              <option value="">Choose a bin</option>{bins.value?.filter((item) => item.kind === 'BIN').map((item) =>
                <option key={item.id} value={item.id}>{item.code} · {item.name}</option>)}
            </select>
          </label>
          {bins.error && <Feedback error={bins.error} retry={bins.reload} />}
          {bins.value && !bins.value.some((item) => item.kind === 'BIN') && <p className="muted">Add a bin at the destination warehouse first.</p>}
          <label className="field full"><span>Transfer reason</span><input name="reason" required maxLength={500} defaultValue={(params.get('reason') ?? '').slice(0, 500)} /></label>
        </div>
      </fieldset>
      {source && <section className="panel" aria-labelledby="source-stock">
        <div className="panel-header"><h2 id="source-stock">Source stock</h2>
          <SearchField label="Search source materials" value={search} onChange={(value) => { setSearch(value); setPage(0); }} />
        </div>
        {positions.loading && <Loading />}
        {positions.error && <Feedback error={positions.error} retry={positions.reload} />}
        {positions.value && <>
          {positions.value.items.length ? <Table label="Available source positions" headers={['Material', 'Bin', 'Available', 'Action']}>
            {positions.value.items.map((stock) => <tr key={stock.id}>
              <td><strong>{stock.material}</strong><small>{stock.sku}</small></td><td>{stock.location}</td>
              <td>{quantity(stock.available)} {stock.unit}</td>
              <td><button type="button" className="button" disabled={stock.available <= 0 || items.length >= 100 || items.some((item) => item.stock.id === stock.id)}
                aria-label={'Add ' + stock.sku + ' from ' + stock.location}
                onClick={() => setItems((chosen) => [...chosen, { stock, requested: String(Math.min(1, stock.available)) }])}>Add</button></td>
            </tr>)}
          </Table> : <Empty>No stock positions match this search.</Empty>}
          <Pagination data={positions.value} onPage={setPage} />
        </>}
      </section>}
      {items.length > 0 && <section className="panel" aria-labelledby="selected-materials">
        <div className="panel-header"><h2 id="selected-materials">Selected materials</h2></div>
        <Table label="Selected materials" headers={['Material', 'Bin', 'Quantity', 'Action']}>
          {items.map(({ stock, requested }) => <tr key={stock.id}>
            <td>{stock.material}<small>{stock.sku}</small></td><td>{stock.location}</td>
            <td><input type="number" min={stock.unit === 'each' ? 1 : 0.001} max={stock.available}
              step={stock.unit === 'each' ? 1 : 0.001} required
              aria-label={'Quantity for ' + stock.sku + ' from ' + stock.location} value={requested}
              onChange={(event) => setItems((chosen) => chosen.map((item) => item.stock.id === stock.id
                ? { ...item, requested: event.target.value } : item))} /> {stock.unit}</td>
            <td><button type="button" className="button" onClick={() => setItems((chosen) => chosen.filter((item) => item.stock.id !== stock.id))}>Remove</button></td>
          </tr>)}
        </Table>
      </section>}
      <div className="actions end"><button className="button primary" disabled={saving || !source || !destination || !bin || !items.length}>
        {saving ? 'Saving…' : 'Save draft'}</button></div>
    </form>
  </>;
}
