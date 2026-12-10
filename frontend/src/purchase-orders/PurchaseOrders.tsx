import { useContext, useState, type FormEvent } from 'react';
import {
  Plus,
  Pencil,
  Search,
  Send,
  CheckCircle,
  Ban,
  X,
  RefreshCw,
  Eye,
  Download,
} from 'lucide-react';
import { AccessContext, request, useResource, queryPath } from '../warehouse/api';
import { Feedback, Loading } from '../warehouse/ui';
import { downloadExport, formatDate, formatMoney } from '../shared/exportDownload';

type Supplier = {
  id: number;
  companyName: string;
  status: 'ACTIVE' | 'INACTIVE';
};

type WarehouseOption = {
  id: number;
  code: string;
  name: string;
};

type Variant = {
  id: number;
  sku: string;
  productName: string;
  inventoryUnit: string;
  sizeSystem: string | null;
  shoeSize: string | null;
  colour: string | null;
};

type OrderLine = {
  id: number;
  variantId: number;
  sku: string;
  productName: string;
  inventoryUnit: string;
  sizeSystem: string | null;
  shoeSize: string | null;
  colour: string | null;
  quantity: number;
  receivedQuantity: number;
  remainingQuantity: number;
  unitPrice: number;
  lineTotal: number;
};

type PurchaseOrder = {
  id: number;
  supplierId: number;
  supplierName: string;
  warehouseId: number | null;
  warehouseName: string | null;
  status: 'DRAFT' | 'SUBMITTED' | 'APPROVED' | 'PARTIALLY_RECEIVED' | 'RECEIVED' | 'CANCELLED';
  totalAmount: number;
  expectedDeliveryDate: string | null;
  notes: string | null;
  createdBy: string;
  submittedBy: string | null;
  approvedBy: string | null;
  cancelledBy: string | null;
  supplierAcknowledgedAt: string | null;
  supplierPromisedDate: string | null;
  supplierNotes: string | null;
  createdAt: string;
  updatedAt: string;
  items: OrderLine[];
};

type DraftLine = {
  variantId: string;
  quantity: string;
  unitPrice: string;
};

const API = '/api/purchase-orders';
const emptyLine: DraftLine = { variantId: '', quantity: '1', unitPrice: '0.01' };

function variantLabel(variant: Variant | OrderLine) {
  return [variant.productName, variant.sku, variant.sizeSystem, variant.shoeSize, variant.colour]
    .filter(Boolean)
    .join(' · ');
}

export default function PurchaseOrders({
  canRead,
  canManage,
  canApprove,
}: {
  canRead: boolean;
  canManage: boolean;
  canApprove: boolean;
}) {
  const token = useContext(AccessContext);
  const [listSearch, setListSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState('');

  const {
    value: orders,
    error: ordersError,
    loading: ordersLoading,
    reload,
  } = useResource<PurchaseOrder[]>(
    canRead || canManage || canApprove
      ? queryPath(API, { search: listSearch, status: statusFilter })
      : null,
  );

  const { value: suppliers, error: suppliersError } = useResource<Supplier[]>(
    canManage ? '/api/suppliers' : null,
  );

  const { value: warehouses } = useResource<WarehouseOption[]>(
    canRead || canManage || canApprove ? `${API}/warehouses` : null,
  );

  const [showForm, setShowForm] = useState(false);
  const [editing, setEditing] = useState<PurchaseOrder | null>(null);
  const [viewing, setViewing] = useState<PurchaseOrder | null>(null);
  const [supplierId, setSupplierId] = useState('');
  const [warehouseId, setWarehouseId] = useState('');
  const [expectedDeliveryDate, setExpectedDeliveryDate] = useState('');
  const [notes, setNotes] = useState('');
  const [lines, setLines] = useState<DraftLine[]>([{ ...emptyLine }]);

  const [search, setSearch] = useState('');
  const [selectedVariants, setSelectedVariants] = useState<Record<number, Variant>>({});

  const variantsPath = showForm ? queryPath(`${API}/variants`, { search }) : null;
  const { value: variants, error: variantsError, loading: variantsLoading } = useResource<Variant[]>(variantsPath);

  const [saving, setSaving] = useState(false);
  const [actionError, setActionError] = useState<Error>();
  const [message, setMessage] = useState('');

  function closeForm() {
    setShowForm(false);
    setEditing(null);
    setSupplierId('');
    setWarehouseId('');
    setExpectedDeliveryDate('');
    setNotes('');
    setLines([{ ...emptyLine }]);
    setSearch('');
    setSelectedVariants({});
    setActionError(undefined);
  }

  function openCreate() {
    setEditing(null);
    setSupplierId('');
    setWarehouseId('');
    setExpectedDeliveryDate('');
    setNotes('');
    setLines([{ ...emptyLine }]);
    setSearch('');
    setSelectedVariants({});
    setActionError(undefined);
    setMessage('');
    setShowForm(true);
  }

  function openEdit(order: PurchaseOrder) {
    const cached: Record<number, Variant> = {};
    order.items.forEach((item) => {
      cached[item.variantId] = {
        id: item.variantId,
        sku: item.sku,
        productName: item.productName,
        inventoryUnit: item.inventoryUnit,
        sizeSystem: item.sizeSystem,
        shoeSize: item.shoeSize,
        colour: item.colour,
      };
    });
    setEditing(order);
    setSupplierId(String(order.supplierId));
    setWarehouseId(order.warehouseId ? String(order.warehouseId) : '');
    setExpectedDeliveryDate(order.expectedDeliveryDate ?? '');
    setNotes(order.notes ?? '');
    setLines(
      order.items.map((item) => ({
        variantId: String(item.variantId),
        quantity: String(item.quantity),
        unitPrice: String(item.unitPrice),
      })),
    );
    setSelectedVariants(cached);
    setSearch('');
    setActionError(undefined);
    setMessage('');
    setShowForm(true);
  }

  function updateLine(index: number, field: keyof DraftLine, value: string) {
    setLines((current) => current.map((line, i) => (i === index ? { ...line, [field]: value } : line)));
  }

  function selectVariant(index: number, value: string) {
    updateLine(index, 'variantId', value);
    const selected = variants?.find((variant) => String(variant.id) === value);
    if (selected) {
      setSelectedVariants((current) => ({ ...current, [selected.id]: selected }));
    }
  }

  function addLine() {
    setLines((current) => [...current, { ...emptyLine }]);
  }

  function removeLine(index: number) {
    setLines((current) => current.filter((_, i) => i !== index));
  }

  const estimatedTotal = lines.reduce((total, line) => {
    const quantity = Number(line.quantity);
    const price = Number(line.unitPrice);
    if (!Number.isFinite(quantity) || !Number.isFinite(price) || quantity <= 0 || price <= 0) return total;
    return total + quantity * price;
  }, 0);

  async function saveOrder(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setActionError(undefined);
    setMessage('');

    if (!supplierId) {
      setActionError(new Error('Please select a supplier.'));
      return;
    }
    if (!lines.length) {
      setActionError(new Error('Add at least one product to the order.'));
      return;
    }
    const invalidLine = lines.some((line) => {
      const quantity = Number(line.quantity);
      const price = Number(line.unitPrice);
      return !line.variantId || !Number.isFinite(quantity) || quantity < 0.001 || !Number.isFinite(price) || price < 0.01;
    });
    if (invalidLine) {
      setActionError(new Error('Select a product for every line and enter a valid quantity and unit price.'));
      return;
    }
    const variantIds = lines.map((line) => Number(line.variantId));
    if (new Set(variantIds).size !== variantIds.length) {
      setActionError(new Error('A product variant cannot appear more than once. Update its quantity in the existing line instead.'));
      return;
    }

    const input = {
      supplierId: Number(supplierId),
      warehouseId: warehouseId ? Number(warehouseId) : null,
      expectedDeliveryDate: expectedDeliveryDate || null,
      notes: notes.trim() || null,
      items: lines.map((line) => ({
        variantId: Number(line.variantId),
        quantity: Number(line.quantity),
        unitPrice: Number(line.unitPrice),
      })),
    };

    setSaving(true);
    try {
      const url = editing ? `${API}/${editing.id}` : API;
      const method = editing ? 'PUT' : 'POST';
      await request<PurchaseOrder>(url, token, { method, body: JSON.stringify(input) });
      const wasEditing = Boolean(editing);
      closeForm();
      setMessage(wasEditing ? 'Purchase order updated successfully.' : 'Purchase order created successfully.');
      reload();
    } catch (failure) {
      setActionError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  async function performAction(order: PurchaseOrder, action: 'submit' | 'approve' | 'cancel') {
    const labels = { submit: 'submit', approve: 'approve', cancel: 'cancel' };
    if (!window.confirm(`Are you sure you want to ${labels[action]} purchase order PO-${order.id}?`)) return;
    setActionError(undefined);
    setMessage('');
    try {
      const updated = await request<PurchaseOrder>(`${API}/${order.id}/${action}`, token, { method: 'POST' });
      const completed = { submit: 'submitted', approve: 'approved', cancel: 'cancelled' };
      setMessage(`Purchase order PO-${order.id} ${completed[action]} successfully.`);
      if (viewing?.id === order.id) setViewing(updated);
      reload();
    } catch (failure) {
      setActionError(failure as Error);
    }
  }

  async function exportFile(path: string, fallback: string) {
    setActionError(undefined);
    try {
      await downloadExport(path, token, fallback);
    } catch (failure) {
      setActionError(failure as Error);
    }
  }

  if (!canRead && !canManage && !canApprove) {
    return <Feedback error={new Error('Your account does not have permission to view purchase orders.')} />;
  }
  if (ordersError) return <Feedback error={ordersError} retry={reload} />;
  if (ordersLoading && !orders) return <Loading>Loading purchase orders…</Loading>;

  return (
    <section>
      <div className="page-heading">
        <div>
          <p className="eyebrow">PROCUREMENT</p>
          <h1>Purchase Orders</h1>
          <p>Create, approve, track deliveries, and export supplier purchase orders.</p>
        </div>
        <div className="actions">
          <button className="button" type="button"
            onClick={() => exportFile(queryPath(`${API}/export/pdf`, { search: listSearch, status: statusFilter }), 'purchase-orders.pdf')}>
            <Download size={16} aria-hidden="true" /> Export PDF
          </button>
          <button className="button" type="button"
            onClick={() => exportFile(queryPath(`${API}/export/excel`, { search: listSearch, status: statusFilter }), 'purchase-orders.xlsx')}>
            <Download size={16} aria-hidden="true" /> Export Excel
          </button>
          {canManage && (
            <button className="button primary" type="button" onClick={openCreate}>
              <Plus size={17} aria-hidden="true" /> New Purchase Order
            </button>
          )}
        </div>
      </div>

      {message && <p role="status" className="feedback success">{message}</p>}
      {actionError && <Feedback error={actionError} />}
      {suppliersError && <Feedback error={suppliersError} />}

      <div className="panel">
        <div className="toolbar">
          <div className="filters">
            <label className="search-field">
              <Search size={16} aria-hidden="true" />
              <input value={listSearch} onChange={(e) => setListSearch(e.target.value)}
                placeholder="Search PO, supplier, warehouse…" aria-label="Search purchase orders" />
            </label>
            <select aria-label="Filter by status" value={statusFilter} onChange={(e) => setStatusFilter(e.target.value)}>
              <option value="">All statuses</option>
              {['DRAFT', 'SUBMITTED', 'APPROVED', 'PARTIALLY_RECEIVED', 'RECEIVED', 'CANCELLED'].map((s) => (
                <option key={s} value={s}>{s.replaceAll('_', ' ')}</option>
              ))}
            </select>
          </div>
          <button className="button" type="button" onClick={reload}>
            <RefreshCw size={16} aria-hidden="true" /> Refresh
          </button>
        </div>

        {!orders?.length ? (
          <p className="empty">No purchase orders found.</p>
        ) : (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>Order</th>
                  <th>Supplier</th>
                  <th>Warehouse</th>
                  <th>Items</th>
                  <th className="numeric">Total</th>
                  <th>Expected Delivery</th>
                  <th>Status</th>
                  <th>Created</th>
                  <th>Actions</th>
                </tr>
              </thead>
              <tbody>
                {orders.map((order) => (
                  <tr key={order.id}>
                    <td>
                      <button type="button" className="cell-link text-button" onClick={() => setViewing(order)}>
                        PO-{order.id}
                      </button>
                    </td>
                    <td>{order.supplierName}</td>
                    <td>{order.warehouseName ?? '—'}</td>
                    <td>{order.items.length}</td>
                    <td className="numeric">{formatMoney(order.totalAmount)}</td>
                    <td>{formatDate(order.expectedDeliveryDate)}</td>
                    <td>
                      <span className={`status status-${order.status.toLowerCase()}`}>
                        {order.status.replaceAll('_', ' ')}
                      </span>
                    </td>
                    <td>{formatDate(order.createdAt)}</td>
                    <td>
                      <div className="actions">
                        <button className="button" type="button" onClick={() => setViewing(order)} title="View details"
                          aria-label={`View purchase order ${order.id}`}>
                          <Eye size={15} aria-hidden="true" />
                        </button>
                        {canManage && order.status === 'DRAFT' && (
                          <>
                            <button className="button" type="button" onClick={() => openEdit(order)} title="Edit draft"
                              aria-label={`Edit purchase order ${order.id}`}>
                              <Pencil size={15} aria-hidden="true" />
                            </button>
                            <button className="button" type="button" onClick={() => performAction(order, 'submit')} title="Submit"
                              aria-label={`Submit purchase order ${order.id}`}>
                              <Send size={15} aria-hidden="true" />
                            </button>
                          </>
                        )}
                        {canApprove && order.status === 'SUBMITTED' && (
                          <button className="button" type="button" onClick={() => performAction(order, 'approve')} title="Approve"
                            aria-label={`Approve purchase order ${order.id}`}>
                            <CheckCircle size={15} aria-hidden="true" />
                          </button>
                        )}
                        {canManage && ['DRAFT', 'SUBMITTED', 'APPROVED'].includes(order.status) && (
                          <button className="button" type="button" onClick={() => performAction(order, 'cancel')} title="Cancel"
                            aria-label={`Cancel purchase order ${order.id}`}>
                            <Ban size={15} aria-hidden="true" />
                          </button>
                        )}
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>

      {viewing && (
        <div className="modal-backdrop">
          <section className="panel modal-dialog wide" role="dialog" aria-modal="true" aria-labelledby="po-view-title">
            <div className="modal-heading">
              <div>
                <p className="eyebrow">PURCHASE ORDER DETAIL</p>
                <h2 id="po-view-title">PO-{viewing.id} · {viewing.supplierName}</h2>
              </div>
              <div className="actions">
                <button className="button" type="button" onClick={() => exportFile(`${API}/${viewing.id}/export/pdf`, `PO-${viewing.id}.pdf`)}>
                  <Download size={15} aria-hidden="true" /> PDF
                </button>
                <button className="button" type="button" onClick={() => exportFile(`${API}/${viewing.id}/export/excel`, `PO-${viewing.id}.xlsx`)}>
                  <Download size={15} aria-hidden="true" /> Excel
                </button>
                <button className="button" type="button" onClick={() => setViewing(null)} aria-label="Close details">
                  <X size={18} aria-hidden="true" />
                </button>
              </div>
            </div>

            <dl className="site-fields">
              <div><dt>Status</dt><dd><span className={`status status-${viewing.status.toLowerCase()}`}>{viewing.status.replaceAll('_', ' ')}</span></dd></div>
              <div><dt>Destination Warehouse</dt><dd>{viewing.warehouseName ?? 'Unspecified'}</dd></div>
              <div><dt>Expected Delivery</dt><dd>{formatDate(viewing.expectedDeliveryDate)}</dd></div>
              <div><dt>Created By</dt><dd>{viewing.createdBy}</dd></div>
              <div><dt>Approved By</dt><dd>{viewing.approvedBy ?? 'Pending'}</dd></div>
              <div><dt>Supplier Promised</dt><dd>{formatDate(viewing.supplierPromisedDate)}</dd></div>
              <div><dt>Total Amount</dt><dd><strong>{formatMoney(viewing.totalAmount)}</strong></dd></div>
            </dl>
            {viewing.notes && <p className="muted">Notes: {viewing.notes}</p>}
            {viewing.supplierNotes && <p className="muted">Supplier note: {viewing.supplierNotes}</p>}

            <div className="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th>SKU</th>
                    <th>Material</th>
                    <th className="numeric">Ordered</th>
                    <th className="numeric">Received</th>
                    <th className="numeric">Remaining</th>
                    <th className="numeric">Unit Price</th>
                    <th className="numeric">Line Total</th>
                  </tr>
                </thead>
                <tbody>
                  {viewing.items.map((item) => (
                    <tr key={item.id}>
                      <td><strong>{item.sku}</strong></td>
                      <td>{item.productName}<small>{item.inventoryUnit}</small></td>
                      <td className="numeric">{item.quantity}</td>
                      <td className="numeric">{item.receivedQuantity}</td>
                      <td className="numeric">{item.remainingQuantity}</td>
                      <td className="numeric">{formatMoney(item.unitPrice)}</td>
                      <td className="numeric">{formatMoney(item.lineTotal)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </section>
        </div>
      )}

      {showForm && canManage && (
        <div className="modal-backdrop">
          <section className="panel supplier-modal" role="dialog" aria-modal="true" aria-labelledby="po-form-title">
            <div className="modal-heading">
              <div>
                <p className="eyebrow">PROCUREMENT</p>
                <h2 id="po-form-title">{editing ? `Edit PO-${editing.id}` : 'Create Purchase Order'}</h2>
              </div>
              <button className="button" type="button" onClick={closeForm} aria-label="Close form">
                <X size={18} aria-hidden="true" />
              </button>
            </div>

            <form onSubmit={saveOrder}>
              <div className="form-grid">
                <label className="field">
                  <span>Supplier</span>
                  <select required value={supplierId} onChange={(e) => setSupplierId(e.target.value)}>
                    <option value="">Select active supplier</option>
                    {(suppliers ?? [])
                      .filter((s) => s.status === 'ACTIVE' || String(s.id) === supplierId)
                      .map((s) => (
                        <option key={s.id} value={s.id}>{s.companyName}</option>
                      ))}
                  </select>
                </label>
                <label className="field">
                  <span>Target Warehouse (optional)</span>
                  <select value={warehouseId} onChange={(e) => setWarehouseId(e.target.value)}>
                    <option value="">Unspecified</option>
                    {(warehouses ?? []).map((w) => (
                      <option key={w.id} value={w.id}>{w.code} · {w.name}</option>
                    ))}
                  </select>
                </label>
                <label className="field">
                  <span>Expected delivery date</span>
                  <input type="date" value={expectedDeliveryDate} onChange={(e) => setExpectedDeliveryDate(e.target.value)} />
                </label>
                <label className="field">
                  <span>Notes</span>
                  <input maxLength={500} value={notes} onChange={(e) => setNotes(e.target.value)} placeholder="Delivery terms or reference" />
                </label>
              </div>

              <div className="toolbar">
                <h3>Order Items</h3>
                <button className="button" type="button" onClick={addLine}>
                  <Plus size={15} aria-hidden="true" /> Add Item
                </button>
              </div>

              <label className="field">
                <span>Search catalogue</span>
                <div className="search-field">
                  <Search size={16} aria-hidden="true" />
                  <input value={search} onChange={(e) => setSearch(e.target.value)}
                    placeholder="Search product name, SKU, size or colour" />
                </div>
              </label>

              {variantsError && <Feedback error={variantsError} />}
              {variantsLoading && <p className="muted">Searching catalogue…</p>}

              {lines.map((line, index) => {
                const cachedVariant = selectedVariants[Number(line.variantId)];
                const availableVariants = [
                  ...(variants ?? []),
                  ...(cachedVariant && !variants?.some((v) => v.id === cachedVariant.id) ? [cachedVariant] : []),
                ];
                const uniqueVariants = Array.from(new Map(availableVariants.map((v) => [v.id, v])).values());

                return (
                  <div className="panel" key={index}>
                    <div className="toolbar">
                      <strong>Item {index + 1}</strong>
                      {lines.length > 1 && (
                        <button className="button" type="button" onClick={() => removeLine(index)} aria-label={`Remove item ${index + 1}`}>
                          <X size={15} aria-hidden="true" />
                        </button>
                      )}
                    </div>
                    <div className="form-grid" style={{ padding: '0 16px 14px' }}>
                      <label className="field full">
                        <span>Product variant</span>
                        <select required value={line.variantId} onChange={(e) => selectVariant(index, e.target.value)}>
                          <option value="">Select product</option>
                          {uniqueVariants.map((variant) => (
                            <option key={variant.id} value={variant.id}>{variantLabel(variant)}</option>
                          ))}
                        </select>
                      </label>
                      <label className="field">
                        <span>Quantity</span>
                        <input type="number" min="0.001" step="0.001" required value={line.quantity}
                          onChange={(e) => updateLine(index, 'quantity', e.target.value)} />
                      </label>
                      <label className="field">
                        <span>Unit price (₹)</span>
                        <input type="number" min="0.01" step="0.01" required value={line.unitPrice}
                          onChange={(e) => updateLine(index, 'unitPrice', e.target.value)} />
                      </label>
                    </div>
                  </div>
                );
              })}

              <div className="toolbar">
                <strong>Estimated total</strong>
                <strong>{formatMoney(estimatedTotal)}</strong>
              </div>

              {actionError && <Feedback error={actionError} />}
              <div className="actions end">
                <button className="button" type="button" onClick={closeForm}>Cancel</button>
                <button className="button primary" type="submit" disabled={saving}>
                  {saving ? 'Saving…' : editing ? 'Save Changes' : 'Create Draft'}
                </button>
              </div>
            </form>
          </section>
        </div>
      )}
    </section>
  );
}
