import { useContext, useState } from 'react';
import { Download } from 'lucide-react';
import {
  AccessContext, type Activity, type Movement, type Page, type StockPosition, type StorageLocation,
  apiResponse, quantity, queryPath, timestamp, useResource,
} from './api';
import { Empty, Feedback, Loading, Pagination, SearchField, Table } from './ui';

export function InventoryPanel({ base, locations }: { base: string; locations: StorageLocation[] }) {
  const token = useContext(AccessContext);
  const [filters, setFilters] = useState({ search: '', category: '', locationId: '', shortageOnly: false });
  const [page, setPage] = useState(0);
  const [exporting, setExporting] = useState(false);
  const [exportError, setExportError] = useState<Error>();
  const positions = useResource<Page<StockPosition>>(queryPath(base + '/inventory', { ...filters, page }));
  const categories = useResource<string[]>(base + '/inventory/categories');

  function change<Key extends keyof typeof filters>(key: Key, value: (typeof filters)[Key]) {
    setFilters((current) => ({ ...current, [key]: value }));
    setPage(0);
  }

  async function exportCsv() {
    setExporting(true);
    setExportError(undefined);
    try {
      const response = await apiResponse(queryPath(base + '/inventory/export', filters), token);
      const href = URL.createObjectURL(await response.blob());
      const link = document.createElement('a');
      link.href = href;
      link.download = response.headers.get('Content-Disposition')?.match(/filename="([^"]+)"/)?.[1] ?? 'inventory.csv';
      link.click();
      window.setTimeout(() => URL.revokeObjectURL(href), 1000);
    } catch (error) {
      setExportError(error as Error);
    } finally {
      setExporting(false);
    }
  }

  return <section className="panel" aria-labelledby="inventory-title">
    <div className="panel-header"><h2 id="inventory-title">Material inventory</h2>
      <button type="button" className="button" onClick={exportCsv} disabled={exporting || positions.loading}>
        <Download size={17} aria-hidden="true" />{exporting ? 'Exporting…' : 'Export CSV'}
      </button></div>
    <div className="filters inventory-filters">
      <SearchField label="Search materials or SKUs" value={filters.search} onChange={(value) => change('search', value)} />
      <select aria-label="Product category" value={filters.category} onChange={(event) => change('category', event.target.value)}>
        <option value="">All categories</option>
        {categories.value?.map((category) => <option key={category}>{category}</option>)}
      </select>
      <select aria-label="Stock location" value={filters.locationId} onChange={(event) => change('locationId', event.target.value)}>
        <option value="">All bins</option>
        {locations.filter((location) => location.kind === 'BIN').map((location) =>
          <option key={location.id} value={location.id}>{location.code} · {location.name}</option>)}
      </select>
      <label className="checkbox"><input type="checkbox" value="true" checked={filters.shortageOnly}
        onChange={(event) => change('shortageOnly', event.target.checked)} />At or below reorder level</label>
    </div>
    {exportError && <Feedback error={exportError} />}
    {categories.error && <Feedback error={categories.error} retry={categories.reload} />}
    {positions.loading && <Loading>Loading inventory…</Loading>}
    {positions.error && <Feedback error={positions.error} retry={positions.reload} />}
    {positions.value && <>
      {positions.value.items.length ? <Table label="Material inventory" headers={['Material', 'Category', 'Bin', 'Unit', 'Physical', 'Unavailable', 'Reserved', 'Available', 'Incoming', 'Outgoing', 'Reorder level']}>
        {positions.value.items.map((stock) => <tr key={stock.id}>
          <td><strong>{stock.material}</strong><small>{stock.sku}</small></td><td>{stock.category}</td><td>{stock.location}</td><td>{stock.unit}</td>
          <td className="numeric">{quantity(stock.physical)}</td><td className="numeric">{quantity(stock.unavailable)}</td><td className="numeric">{quantity(stock.reserved)}</td>
          <td className={'numeric ' + (stock.available <= stock.reorderLevel ? 'low' : '')}>{quantity(stock.available)}
            {stock.available <= stock.reorderLevel && <small>Low stock</small>}</td>
          <td className="numeric">{quantity(stock.incoming)}</td><td className="numeric">{quantity(stock.outgoing)}</td>
          <td className="numeric">{quantity(stock.reorderLevel)}</td>
        </tr>)}
      </Table> : <Empty>No stock positions match this view.</Empty>}
      <Pagination data={positions.value} onPage={setPage} />
    </>}
  </section>;
}

export function HistoryPanel({ base, kind }: { base: string; kind: 'movements' | 'activity' }) {
  const [search, setSearch] = useState('');
  const [page, setPage] = useState(0);
  const isMovement = kind === 'movements';
  const entries = useResource<Page<Movement | Activity>>(queryPath(base + '/' + kind, { search, page }));
  const title = isMovement ? 'Stock movement history' : 'Warehouse activity';
  return <section className="panel" aria-labelledby="history-title">
    <div className="panel-header"><h2 id="history-title">{title}</h2>
      {isMovement && <SearchField label="Search stock movements" value={search} onChange={(value) => { setSearch(value); setPage(0); }} />}
    </div>
    {entries.loading && <Loading>Loading history…</Loading>}
    {entries.error && <Feedback error={entries.error} retry={entries.reload} />}
    {entries.value && <>
      {entries.value.items.length ? <Table label={title} headers={isMovement
        ? ['Date', 'Movement', 'Material', 'Bin', 'Quantity', 'Reference', 'Actor']
        : ['Date', 'Action', 'Details', 'Actor']}>
        {entries.value.items.map((row) => 'sku' in row ? <tr key={row.id}>
          <td>{timestamp(row.occurredAt)}</td><td className="type">{row.type.toLowerCase().replaceAll('_', ' ')}</td>
          <td>{row.material}<small>{row.sku}</small></td><td>{row.location}</td>
          <td className="numeric">{row.quantity > 0 ? '+' : ''}{quantity(row.quantity)} {row.unit}</td><td>{row.reference}</td><td>{row.actor}</td>
        </tr> : <tr key={row.id}>
          <td>{timestamp(row.occurredAt)}</td><td className="type">{row.action.toLowerCase().replaceAll('_', ' ')}</td><td>{row.detail}</td><td>{row.actor}</td>
        </tr>)}
      </Table> : <Empty>No history matches this view.</Empty>}
      <Pagination data={entries.value} onPage={setPage} />
    </>}
  </section>;
}
