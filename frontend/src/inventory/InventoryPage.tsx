import { useState } from 'react';
import { Boxes, CircleAlert, History, Layers3, ShieldAlert } from 'lucide-react';
import { useAuth } from '../auth/api';
import StockAdjustments from './StockAdjustments';
import { type Page, quantity, queryPath, timestamp, useResource } from '../warehouse/api';
import { Empty, Feedback, Loading, PageHeading, Pagination, SearchField, Table } from '../warehouse/ui';
import {
  inventoryApi,
  type InventoryPosition,
  type InventorySummary,
  type PermittedWarehouse,
  type StockMovement,
} from './api';

type InventoryTab = 'positions' | 'movements' | 'adjustments';

const MOVEMENT_TYPES = [
  'RECEIPT',
  'GRN_DAMAGED',
  'DISPATCH',
  'PROJECT_DISPATCH',
  'SALE',
  'TRANSFER_OUT',
  'TRANSFER_IN',
  'TRANSFER_DAMAGED',
  'ADJUSTMENT_IN',
  'ADJUSTMENT_OUT',
  'REVERSAL',
];

export default function InventoryPage() {
  const { hasPermission, profile } = useAuth();
  const canRead = hasPermission('inventory.read');
  const canPropose = hasPermission('inventory.adjust');
  const canApprove = hasPermission('inventory.adjust.approve');
  const [adjusting, setAdjusting] = useState<InventoryPosition>();

  const [tab, setTab] = useState<InventoryTab>('positions');
  const [warehouseId, setWarehouseId] = useState('');
  const [search, setSearch] = useState('');
  const [lowStockOnly, setLowStockOnly] = useState(false);
  const [movementType, setMovementType] = useState('');
  const [posPage, setPosPage] = useState(0);
  const [movPage, setMovPage] = useState(0);

  const warehouses = useResource<PermittedWarehouse[]>(canRead ? inventoryApi + '/warehouses' : null);
  const summary = useResource<InventorySummary>(
    canRead ? queryPath(inventoryApi + '/summary', { warehouseId: warehouseId || undefined }) : null,
  );
  const positions = useResource<Page<InventoryPosition>>(
    canRead && tab === 'positions'
      ? queryPath(inventoryApi + '/positions', {
          warehouseId: warehouseId || undefined,
          search,
          lowStockOnly: lowStockOnly ? 'true' : undefined,
          page: posPage,
          size: 12,
        })
      : null,
  );
  const movements = useResource<Page<StockMovement>>(
    canRead && tab === 'movements'
      ? queryPath(inventoryApi + '/movements', {
          warehouseId: warehouseId || undefined,
          movementType: movementType || undefined,
          search,
          page: movPage,
          size: 15,
        })
      : null,
  );

  if (!canRead) {
    return <Feedback error={new Error('You do not have permission to view core inventory balances.')} />;
  }

  return (
    <>
      <PageHeading
        title="Core inventory & ledger"
        description="Authoritative scoped stock balances (available = physical - reserved - unavailable) and immutable movement history."
      />

      {summary.error && <Feedback error={summary.error} retry={summary.reload} />}
      {summary.value && (
        <section className="metrics" aria-label="Inventory metrics">
          <article className="metric">
            <div className="metric-label">
              <Boxes size={17} aria-hidden="true" />
              Available units
            </div>
            <div className="metric-value">{quantity(summary.value.totalAvailable)}</div>
            <div className="muted">
              Physical {quantity(summary.value.totalPhysical)} · Reserved {quantity(summary.value.totalReserved)} · Unavail{' '}
              {quantity(summary.value.totalUnavailable)}
            </div>
          </article>
          <article className="metric">
            <div className="metric-label">
              <Layers3 size={17} aria-hidden="true" />
              Positions / SKUs
            </div>
            <div className="metric-value">{quantity(summary.value.positionCount)}</div>
            <div className="muted">
              {quantity(summary.value.distinctVariants)} SKUs across {quantity(summary.value.warehouseCount)} warehouse(s)
            </div>
          </article>
          <article className="metric">
            <div className="metric-label">
              <CircleAlert size={17} aria-hidden="true" />
              Low stock lines
            </div>
            <div className="metric-value">{quantity(summary.value.lowStockCount)}</div>
            <div className="muted">Available ≤ reorder level</div>
          </article>
          <article className="metric">
            <div className="metric-label">
              <ShieldAlert size={17} aria-hidden="true" />
              Stock valuation
            </div>
            <div className="metric-value">
              {summary.value.costRedacted || summary.value.totalInventoryValue === null
                ? 'Restricted'
                : new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', maximumFractionDigits: 2 }).format(
                    summary.value.totalInventoryValue,
                  )}
            </div>
            <div className="muted">
              {summary.value.costRedacted ? 'Requires inventory.cost.read' : 'Across permitted scope'}
            </div>
          </article>
        </section>
      )}

      <div className="tabs" role="tablist" aria-label="Inventory sections">
        <button
          type="button"
          role="tab"
          aria-selected={tab === 'positions'}
          className={tab === 'positions' ? 'selected' : ''}
          onClick={() => setTab('positions')}
        >
          Stock positions
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={tab === 'movements'}
          className={tab === 'movements' ? 'selected' : ''}
          onClick={() => setTab('movements')}
        >
          Movement ledger
        </button>
        {(canPropose || canApprove) && <button type="button" role="tab"
          aria-selected={tab === 'adjustments'} className={tab === 'adjustments' ? 'selected' : ''}
          onClick={() => setTab('adjustments')}>Stock adjustments</button>}
      </div>

      {tab === 'adjustments' && (canPropose || canApprove) && <StockAdjustments
        position={adjusting} canApprove={canApprove} subject={profile?.subject ?? ''}
        clearPosition={() => setAdjusting(undefined)} reloadStock={summary.reload}
      />}

      {tab !== 'adjustments' && <section className="panel" aria-labelledby="inventory-table-heading">
        <div className="panel-header">
          <div className="panel-title">
            {tab === 'positions' ? <Boxes size={19} aria-hidden="true" /> : <History size={19} aria-hidden="true" />}
            <h2 id="inventory-table-heading">
              {tab === 'positions' ? 'Warehouse stock positions' : 'Stock movement history'}
            </h2>
          </div>
          <div className="filters">
            <SearchField
              label={tab === 'positions' ? 'Search SKU, material, bin' : 'Search SKU, reference, actor'}
              value={search}
              onChange={(value) => {
                setSearch(value);
                setPosPage(0);
                setMovPage(0);
              }}
            />
            <select
              aria-label="Filter by warehouse"
              value={warehouseId}
              onChange={(e) => {
                setWarehouseId(e.target.value);
                setPosPage(0);
                setMovPage(0);
              }}
            >
              <option value="">All permitted warehouses</option>
              {warehouses.value?.map((w) => (
                <option key={w.id} value={String(w.id)}>
                  {w.name} ({w.code})
                </option>
              ))}
            </select>
            {tab === 'positions' ? (
              <label className="checkbox">
                <input
                  type="checkbox"
                  checked={lowStockOnly}
                  onChange={(e) => {
                    setLowStockOnly(e.target.checked);
                    setPosPage(0);
                  }}
                />
                <span>Low stock only</span>
              </label>
            ) : (
              <select
                aria-label="Filter by movement type"
                value={movementType}
                onChange={(e) => {
                  setMovementType(e.target.value);
                  setMovPage(0);
                }}
              >
                <option value="">All movement types</option>
                {MOVEMENT_TYPES.map((type) => (
                  <option key={type} value={type}>
                    {type}
                  </option>
                ))}
              </select>
            )}
          </div>
        </div>

        <p className="muted section-note">
          The movement ledger records stock changes and their references.
        </p>

        {tab === 'positions' && (
          <>
            {positions.loading && <Loading>Loading stock positions…</Loading>}
            {positions.error && <Feedback error={positions.error} retry={positions.reload} />}
            {positions.value && (
              <>
                {positions.value.items.length ? (
                  <Table
                    label="Inventory positions"
                    headers={[
                      'SKU & Material',
                      'Warehouse & Bin',
                      'Physical',
                      'Reserved',
                      'Unavailable',
                      'Available',
                      'In / Out',
                      'Valuation',
                      ...(canPropose ? ['Actions'] : []),
                    ]}
                  >
                    {positions.value.items.map((row) => (
                      <tr key={row.id}>
                        <td>
                          <strong className="mono">{row.sku}</strong>
                          <small>
                            {row.materialName} · {row.categoryName}
                          </small>
                        </td>
                        <td>
                          <strong>{row.warehouseName}</strong>
                          <small>
                            {row.warehouseCode} · {row.locationCode}
                          </small>
                        </td>
                        <td>
                          {quantity(row.physical)} <small>{row.unit}</small>
                        </td>
                        <td>{quantity(row.reserved)}</td>
                        <td>{quantity(row.unavailable)}</td>
                        <td>
                          <strong>{quantity(row.available)}</strong>
                          {row.belowReorder && <small className="field-error">Below reorder ({quantity(row.reorderLevel)})</small>}
                        </td>
                        <td>
                          <small>
                            +{quantity(row.incoming)} / -{quantity(row.outgoing)}
                          </small>
                        </td>
                        <td>
                          {row.costRedacted || row.inventoryValue === null ? (
                            <span className="muted">Restricted</span>
                          ) : (
                            quantity(row.inventoryValue)
                          )}
                        </td>
                        {canPropose && <td><button type="button" className="button"
                          onClick={() => { setAdjusting(row); setTab('adjustments'); }}>Request adjustment</button></td>}
                      </tr>
                    ))}
                  </Table>
                ) : (
                  <Empty>No inventory positions found in your permitted warehouse scope.</Empty>
                )}
                <Pagination data={positions.value} onPage={setPosPage} />
              </>
            )}
          </>
        )}

        {tab === 'movements' && (
          <>
            {movements.loading && <Loading>Loading stock movements…</Loading>}
            {movements.error && <Feedback error={movements.error} retry={movements.reload} />}
            {movements.value && (
              <>
                {movements.value.items.length ? (
                  <Table
                    label="Stock movements"
                    headers={['Occurred', 'Type', 'SKU & Material', 'Location', 'Delta', 'Before → After', 'Reference', 'Actor']}
                  >
                    {movements.value.items.map((m) => (
                      <tr key={m.id}>
                        <td>{timestamp(m.occurredAt)}</td>
                        <td>
                          <strong className="mono">{m.movementType}</strong>
                        </td>
                        <td>
                          <strong className="mono">{m.sku}</strong>
                          <small>{m.materialName}</small>
                        </td>
                        <td>
                          {m.warehouseCode} · {m.locationCode}
                        </td>
                        <td>
                          <strong>
                            {m.quantityDelta > 0 ? `+${quantity(m.quantityDelta)}` : quantity(m.quantityDelta)}
                          </strong>{' '}
                          <small>{m.unit}</small>
                        </td>
                        <td>
                          {m.beforePhysical != null && m.afterPhysical != null ? (
                            <span className="mono">
                              {quantity(m.beforePhysical)} → {quantity(m.afterPhysical)}
                            </span>
                          ) : (
                            '—'
                          )}
                        </td>
                        <td>
                          <div>{m.reference}</div>
                          {m.sourceType && (
                            <small className="mono">
                              {m.sourceType}
                              {m.sourceId ? ` #${m.sourceId}` : ''}
                            </small>
                          )}
                        </td>
                        <td>{m.actor}</td>
                      </tr>
                    ))}
                  </Table>
                ) : (
                  <Empty>No stock movements match these filters.</Empty>
                )}
                <Pagination data={movements.value} onPage={setMovPage} />
              </>
            )}
          </>
        )}
      </section>}
    </>
  );
}
