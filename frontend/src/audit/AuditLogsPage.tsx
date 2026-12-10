import { useState } from 'react';
import { RefreshCw, Search, ShieldCheck } from 'lucide-react';
import { queryPath, useResource } from '../warehouse/api';
import { Empty, Feedback, Loading, PageHeading } from '../warehouse/ui';

type AuditEvent = {
  id: number;
  eventId: string;
  occurredAt: string;
  actorSubject: string;
  category: string;
  action: string;
  entityType: string;
  entityId: string;
  warehouseId?: number | null;
  projectId?: number | null;
  outcome: string;
  detail: string;
  metadata?: Record<string, unknown>;
};

type AuditPage = {
  items: AuditEvent[];
  total: number;
  page: number;
  size: number;
};

export default function AuditLogsPage() {
  const [search, setSearch] = useState('');
  const [category, setCategory] = useState('');
  const [outcome, setOutcome] = useState('');
  const [page, setPage] = useState(0);

  const path = queryPath('/api/audit-events', {
    page,
    size: 25,
    category: category || undefined,
    outcome: outcome || undefined,
    search: search || undefined,
  });
  const { value, loading, error, reload } = useResource<AuditPage>(path);

  return (
    <section>
      <PageHeading
        title="Security & Business Audit Log"
        description="Immutable persisted audit trail across authentication, RBAC, inventory, procurement, and sales."
        action={
          <button className="button" type="button" onClick={reload}>
            <RefreshCw size={16} aria-hidden="true" />
            Refresh
          </button>
        }
      />

      <section className="panel">
        <div className="toolbar">
          <div className="filters">
            <label className="search-field">
              <Search size={16} aria-hidden="true" />
              <input
                aria-label="Search audit events"
                placeholder="Search actor, action, entity, detail…"
                value={search}
                onChange={(e) => {
                  setSearch(e.target.value);
                  setPage(0);
                }}
              />
            </label>
            <select
              aria-label="Audit category"
              value={category}
              onChange={(e) => {
                setCategory(e.target.value);
                setPage(0);
              }}
            >
              <option value="">All categories</option>
              <option value="AUTH">Auth</option>
              <option value="RBAC">RBAC</option>
              <option value="INVENTORY">Inventory</option>
              <option value="PROCUREMENT">Procurement</option>
              <option value="SALES">Sales</option>
              <option value="CATALOG">Catalogue</option>
            </select>
            <select
              aria-label="Audit outcome"
              value={outcome}
              onChange={(e) => {
                setOutcome(e.target.value);
                setPage(0);
              }}
            >
              <option value="">All outcomes</option>
              <option value="SUCCESS">Success</option>
              <option value="FAILURE">Failure</option>
            </select>
          </div>
          {value && (
            <span className="muted">
              <ShieldCheck size={15} aria-hidden="true" /> {value.total} event(s)
            </span>
          )}
        </div>

        {loading && !value && <Loading>Loading audit trail…</Loading>}
        {error && <Feedback error={error} retry={reload} />}
        {value && (
          <>
            {value.items.length === 0 ? (
              <Empty>No audit events match the selected filters.</Empty>
            ) : (
              <div className="table-wrap">
                <table>
                  <thead>
                    <tr>
                      <th>Timestamp (UTC)</th>
                      <th>Actor</th>
                      <th>Category / Action</th>
                      <th>Entity</th>
                      <th>Outcome</th>
                      <th>Detail</th>
                    </tr>
                  </thead>
                  <tbody>
                    {value.items.map((ev) => (
                      <tr key={ev.eventId}>
                        <td><small>{ev.occurredAt.replace('T', ' ').slice(0, 19)}</small></td>
                        <td><strong>{ev.actorSubject}</strong></td>
                        <td>
                          <strong>{ev.category}</strong>
                          <small>{ev.action}</small>
                        </td>
                        <td>
                          {ev.entityType} #{ev.entityId}
                        </td>
                        <td>
                          <span className={`status ${ev.outcome === 'SUCCESS' ? 'status-active' : 'status-dead'}`}>
                            {ev.outcome}
                          </span>
                        </td>
                        <td><small>{ev.detail}</small></td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}

            {value.total > value.size && (
              <div className="pagination">
                <button
                  className="button"
                  type="button"
                  disabled={page === 0}
                  onClick={() => setPage((p) => Math.max(0, p - 1))}
                >
                  Previous
                </button>
                <span>
                  Page {page + 1} of {Math.max(1, Math.ceil(value.total / value.size))}
                </span>
                <button
                  className="button"
                  type="button"
                  disabled={(page + 1) * value.size >= value.total}
                  onClick={() => setPage((p) => p + 1)}
                >
                  Next
                </button>
              </div>
            )}
          </>
        )}
      </section>
    </section>
  );
}
