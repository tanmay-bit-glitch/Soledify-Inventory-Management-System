import { useState } from 'react';
import { Link } from 'react-router-dom';
import { type Page, queryPath, timestamp, useResource } from '../warehouse/api';
import { Empty, Feedback, Loading, PageHeading, Pagination, SearchField, Table } from '../warehouse/ui';
import { type Transfer, statuses, transferApi } from './api';

export function TransferStatus({ status }: { status: Transfer['status'] }) {
  return <span className={status === 'COMPLETED' ? 'status active' : 'status'}>{statuses[status]}</span>;
}

export default function TransferList() {
  const [search, setSearch] = useState('');
  const [status, setStatus] = useState('');
  const [page, setPage] = useState(0);
  const result = useResource<Page<Transfer>>(queryPath(transferApi, { search, status, page }));
  const capabilities = useResource<{ canCreate: boolean }>(transferApi + '/capabilities');
  return <>
    <PageHeading title="Stock transfers" description="Track movements between warehouses."
      action={capabilities.value?.canCreate && <Link to="/transfers/new" className="button primary">New transfer</Link>} />
    <section className="panel" aria-label="Transfer requests">
      <div className="panel-header"><h2>Transfer requests</h2><div className="filters">
        <SearchField label="Search transfers" value={search} onChange={(value) => { setSearch(value); setPage(0); }} />
        <select aria-label="Transfer status" value={status} onChange={(event) => { setStatus(event.target.value); setPage(0); }}>
          <option value="">All statuses</option>
          {Object.entries(statuses).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
        </select>
      </div></div>
      {capabilities.error && <Feedback error={capabilities.error} retry={capabilities.reload} />}
      {result.loading && <Loading />}
      {result.error && <Feedback error={result.error} retry={result.reload} />}
      {result.value && <>
        {result.value.items.length ? <Table label="Transfer requests" headers={['Transfer', 'Source', 'Destination', 'Status', 'Updated']}>
          {result.value.items.map((row) => <tr key={row.id}>
            <td><Link className="cell-link" to={'/transfers/' + row.id}>TR-{row.id}</Link></td>
            <td>{row.source}</td><td>{row.destination}</td><td><TransferStatus status={row.status} /></td><td>{timestamp(row.updatedAt)}</td>
          </tr>)}
        </Table> : <Empty>No transfers match this view.</Empty>}
        <Pagination data={result.value} onPage={setPage} />
      </>}
    </section>
  </>;
}
