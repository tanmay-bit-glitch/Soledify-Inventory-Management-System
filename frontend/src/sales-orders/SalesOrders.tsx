import { useContext, useState, type FormEvent } from 'react';
import {
  Plus, Search, Pencil, CheckCircle, Truck, PackageCheck, Ban,
  RefreshCw, Eye, Download, X, ShoppingCart,
} from 'lucide-react';
import { AccessContext, queryPath, request, useResource } from '../warehouse/api';
import { Feedback, Loading } from '../warehouse/ui';
import { downloadExport, formatDate, formatMoney } from '../shared/exportDownload';

type CustomerOption = { id: number; code: string; companyName: string; address: string; status: string };
type WarehouseOption = { id: number; code: string; name: string };
type EmployeeOption = { subject: string; fullName: string; department: string; roleTitle: string };
type Variant = { id: number; sku: string; productName: string; inventoryUnit: string; suggestedPrice: number; availableStock: number };

type SalesOrderLine = {
  id: number;
  variantId: number;
  sku: string;
  productName: string;
  inventoryUnit: string;
  quantity: number;
  fulfilledQuantity: number;
  remainingQuantity: number;
  unitPrice: number;
  discountPercent: number;
  taxPercent: number;
  lineTotal: number;
};

type SalesOrder = {
  id: number;
  orderNumber: string;
  customerId: number;
  customerCode: string;
  customerName: string;
  quotationId: number | null;
  quoteNumber: string | null;
  warehouseId: number;
  warehouseCode: string;
  warehouseName: string;
  status: 'DRAFT' | 'CONFIRMED' | 'PARTIALLY_SHIPPED' | 'SHIPPED' | 'DELIVERED' | 'CANCELLED';
  orderDate: string;
  expectedDeliveryDate: string | null;
  subtotal: number;
  discountAmount: number;
  taxAmount: number;
  totalAmount: number;
  shippingAddress: string | null;
  notes: string | null;
  salespersonSubject: string;
  salespersonName: string;
  confirmedBy: string | null;
  createdBy: string;
  createdAt: string;
  items: SalesOrderLine[];
};

type DraftLine = {
  variantId: string;
  quantity: string;
  unitPrice: string;
  discountPercent: string;
  taxPercent: string;
};

const API = '/api/sales-orders';
const emptyLine: DraftLine = { variantId: '', quantity: '1', unitPrice: '100', discountPercent: '0', taxPercent: '18' };

export default function SalesOrders({ canManage }: { canManage: boolean }) {
  const token = useContext(AccessContext);
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState('');
  const [warehouseFilter, setWarehouseFilter] = useState('');

  const { value: orders, error, reload } = useResource<SalesOrder[]>(
    queryPath(API, { search, status: statusFilter, warehouseId: warehouseFilter }),
  );
  const { value: customers } = useResource<CustomerOption[]>(`${API}/customers`);
  const { value: warehouses } = useResource<WarehouseOption[]>(`${API}/warehouses`);
  const { value: employees } = useResource<EmployeeOption[]>(`${API}/employees`);

  const [showForm, setShowForm] = useState(false);
  const [editing, setEditing] = useState<SalesOrder | null>(null);
  const [viewing, setViewing] = useState<SalesOrder | null>(null);
  const [shippingOrder, setShippingOrder] = useState<SalesOrder | null>(null);
  const [shipQuantities, setShipQuantities] = useState<Record<number, string>>({});
  const [shipReference, setShipReference] = useState('');

  const [customerId, setCustomerId] = useState('');
  const [warehouseId, setWarehouseId] = useState('');
  const [orderDate, setOrderDate] = useState(new Date().toISOString().slice(0, 10));
  const [expectedDeliveryDate, setExpectedDeliveryDate] = useState('');
  const [shippingAddress, setShippingAddress] = useState('');
  const [salespersonSubject, setSalespersonSubject] = useState('');
  const [notes, setNotes] = useState('');
  const [lines, setLines] = useState<DraftLine[]>([{ ...emptyLine }]);
  const [variantSearch, setVariantSearch] = useState('');
  const [cachedVariants, setCachedVariants] = useState<Record<number, Variant>>({});

  const { value: variants } = useResource<Variant[]>(
    showForm ? queryPath(`${API}/variants`, { search: variantSearch, warehouseId: warehouseId || undefined }) : null,
  );

  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState('');
  const [actionError, setActionError] = useState<Error>();

  function openCreate() {
    setEditing(null);
    setCustomerId('');
    setWarehouseId(warehouses?.[0] ? String(warehouses[0].id) : '');
    setOrderDate(new Date().toISOString().slice(0, 10));
    setExpectedDeliveryDate('');
    setShippingAddress('');
    setSalespersonSubject(employees?.[0]?.subject ?? '');
    setNotes('');
    setLines([{ ...emptyLine }]);
    setVariantSearch('');
    setCachedVariants({});
    setActionError(undefined);
    setMessage('');
    setShowForm(true);
  }

  function openEdit(order: SalesOrder) {
    const cache: Record<number, Variant> = {};
    order.items.forEach((item) => {
      cache[item.variantId] = {
        id: item.variantId,
        sku: item.sku,
        productName: item.productName,
        inventoryUnit: item.inventoryUnit,
        suggestedPrice: item.unitPrice,
        availableStock: 0,
      };
    });
    setEditing(order);
    setCustomerId(String(order.customerId));
    setWarehouseId(String(order.warehouseId));
    setOrderDate(order.orderDate);
    setExpectedDeliveryDate(order.expectedDeliveryDate ?? '');
    setShippingAddress(order.shippingAddress ?? '');
    setSalespersonSubject(order.salespersonSubject);
    setNotes(order.notes ?? '');
    setLines(
      order.items.map((i) => ({
        variantId: String(i.variantId),
        quantity: String(i.quantity),
        unitPrice: String(i.unitPrice),
        discountPercent: String(i.discountPercent),
        taxPercent: String(i.taxPercent),
      })),
    );
    setCachedVariants(cache);
    setVariantSearch('');
    setActionError(undefined);
    setMessage('');
    setShowForm(true);
  }

  function handleCustomerChange(val: string) {
    setCustomerId(val);
    const c = customers?.find((item) => String(item.id) === val);
    if (c && !shippingAddress) setShippingAddress(c.address);
  }

  function updateLine(index: number, field: keyof DraftLine, value: string) {
    setLines((prev) => prev.map((line, i) => (i === index ? { ...line, [field]: value } : line)));
  }

  function selectVariant(index: number, value: string) {
    const found = variants?.find((v) => String(v.id) === value);
    setLines((prev) =>
      prev.map((line, i) =>
        i === index
          ? {
              ...line,
              variantId: value,
              unitPrice: found && found.suggestedPrice > 0 ? String(found.suggestedPrice) : line.unitPrice,
            }
          : line,
      ),
    );
    if (found) setCachedVariants((c) => ({ ...c, [found.id]: found }));
  }

  const estimatedTotal = lines.reduce((sum, l) => {
    const q = Number(l.quantity) || 0;
    const p = Number(l.unitPrice) || 0;
    const d = Number(l.discountPercent) || 0;
    const t = Number(l.taxPercent) || 0;
    const net = q * p * (1 - d / 100);
    return sum + net * (1 + t / 100);
  }, 0);

  async function saveOrder(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setActionError(undefined);
    setMessage('');
    const variantIds = lines.map((l) => Number(l.variantId));
    if (new Set(variantIds).size !== variantIds.length) {
      setActionError(new Error('Each product variant can appear only once.'));
      return;
    }
    const sp = employees?.find((e) => e.subject === salespersonSubject);
    setSaving(true);
    try {
      const payload = {
        customerId: Number(customerId),
        warehouseId: Number(warehouseId),
        orderDate,
        expectedDeliveryDate: expectedDeliveryDate || null,
        shippingAddress: shippingAddress.trim() || null,
        notes: notes.trim() || null,
        salespersonSubject: salespersonSubject || null,
        salespersonName: sp?.fullName ?? null,
        items: lines.map((l) => ({
          variantId: Number(l.variantId),
          quantity: Number(l.quantity),
          unitPrice: Number(l.unitPrice),
          discountPercent: Number(l.discountPercent) || 0,
          taxPercent: Number(l.taxPercent) || 0,
        })),
      };
      const url = editing ? `${API}/${editing.id}` : API;
      const method = editing ? 'PUT' : 'POST';
      await request<SalesOrder>(url, token, { method, body: JSON.stringify(payload) });
      setShowForm(false);
      setMessage(editing ? 'Sales order updated.' : 'Sales order draft created.');
      reload();
    } catch (failure) {
      setActionError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  async function orderAction(order: SalesOrder, action: 'confirm' | 'deliver' | 'cancel') {
    const prompts = {
      confirm: `Confirm ${order.orderNumber} and reserve stock from ${order.warehouseName}?`,
      deliver: `Mark ${order.orderNumber} as DELIVERED?`,
      cancel: `Cancel ${order.orderNumber} (any reserved stock will be released)?`,
    };
    if (!window.confirm(prompts[action])) return;
    setActionError(undefined);
    setMessage('');
    try {
      const updated = await request<SalesOrder>(`${API}/${order.id}/${action}`, token, { method: 'POST' });
      setMessage(`${updated.orderNumber} is now ${updated.status.replaceAll('_', ' ')}.`);
      if (viewing?.id === order.id) setViewing(updated);
      reload();
    } catch (failure) {
      setActionError(failure as Error);
    }
  }

  function openShipModal(order: SalesOrder) {
    const initial: Record<number, string> = {};
    order.items.forEach((item) => {
      if (item.remainingQuantity > 0) initial[item.id] = String(item.remainingQuantity);
    });
    setShipQuantities(initial);
    setShipReference('');
    setActionError(undefined);
    setShippingOrder(order);
  }

  async function submitShipment(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!shippingOrder) return;
    const items = shippingOrder.items
      .map((line) => ({ salesOrderItemId: line.id, quantity: Number(shipQuantities[line.id]) || 0 }))
      .filter((line) => line.quantity > 0);
    if (items.length === 0) {
      setActionError(new Error('Enter a positive shipment quantity for at least one line.'));
      return;
    }
    setSaving(true);
    setActionError(undefined);
    try {
      const updated = await request<SalesOrder>(`${API}/${shippingOrder.id}/ship`, token, {
        method: 'POST',
        body: JSON.stringify({ reference: shipReference.trim() || null, items }),
      });
      setShippingOrder(null);
      setMessage(`Recorded shipment for ${updated.orderNumber} (${updated.status.replaceAll('_', ' ')}).`);
      if (viewing?.id === updated.id) setViewing(updated);
      reload();
    } catch (failure) {
      setActionError(failure as Error);
    } finally {
      setSaving(false);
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

  if (error) return <Feedback error={error} retry={reload} />;
  if (!orders) return <Loading>Loading sales orders…</Loading>;

  return (
    <section>
      <div className="page-heading">
        <div>
          <p className="eyebrow">COMMERCIAL</p>
          <h1>Sales Orders</h1>
          <p>Confirm customer orders with stock reservation, fulfill shipments, and track deliveries.</p>
        </div>
        <div className="actions">
          <button className="button" type="button"
            onClick={() => exportFile(queryPath(`${API}/export/pdf`, { search, status: statusFilter, warehouseId: warehouseFilter }), 'sales-orders.pdf')}>
            <Download size={16} aria-hidden="true" /> Export PDF
          </button>
          <button className="button" type="button"
            onClick={() => exportFile(queryPath(`${API}/export/excel`, { search, status: statusFilter, warehouseId: warehouseFilter }), 'sales-orders.xlsx')}>
            <Download size={16} aria-hidden="true" /> Export Excel
          </button>
          {canManage && (
            <button className="button primary" type="button" onClick={openCreate}>
              <Plus size={17} aria-hidden="true" /> New Sales Order
            </button>
          )}
        </div>
      </div>

      {message && <p role="status" className="feedback success">{message}</p>}
      {actionError && <Feedback error={actionError} />}

      <div className="panel">
        <div className="toolbar">
          <div className="filters">
            <label className="search-field">
              <Search size={16} aria-hidden="true" />
              <input value={search} onChange={(e) => setSearch(e.target.value)}
                placeholder="Search order, customer, salesperson…" aria-label="Search sales orders" />
            </label>
            <select aria-label="Order status" value={statusFilter} onChange={(e) => setStatusFilter(e.target.value)}>
              <option value="">All statuses</option>
              {['DRAFT', 'CONFIRMED', 'PARTIALLY_SHIPPED', 'SHIPPED', 'DELIVERED', 'CANCELLED'].map((s) => (
                <option key={s} value={s}>{s.replaceAll('_', ' ')}</option>
              ))}
            </select>
            <select aria-label="Filter warehouse" value={warehouseFilter} onChange={(e) => setWarehouseFilter(e.target.value)}>
              <option value="">All warehouses</option>
              {(warehouses ?? []).map((w) => <option key={w.id} value={w.id}>{w.code} · {w.name}</option>)}
            </select>
          </div>
          <button className="button" type="button" onClick={reload}><RefreshCw size={16} aria-hidden="true" /> Refresh</button>
        </div>

        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Order</th>
                <th>Customer</th>
                <th>Warehouse</th>
                <th>Salesperson</th>
                <th>Order Date</th>
                <th className="numeric">Total</th>
                <th>Status</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              {orders.map((o) => (
                <tr key={o.id}>
                  <td>
                    <button type="button" className="cell-link text-button" onClick={() => setViewing(o)}>{o.orderNumber}</button>
                    {o.quoteNumber && <small>From {o.quoteNumber}</small>}
                  </td>
                  <td>{o.customerName}<small>{o.customerCode}</small></td>
                  <td>{o.warehouseCode} · {o.warehouseName}</td>
                  <td>{o.salespersonName}</td>
                  <td>{formatDate(o.orderDate)}</td>
                  <td className="numeric">{formatMoney(o.totalAmount)}</td>
                  <td><span className={`status status-${o.status.toLowerCase()}`}>{o.status.replaceAll('_', ' ')}</span></td>
                  <td>
                    <div className="actions">
                      <button className="button" type="button" onClick={() => setViewing(o)} title="View order" aria-label={`View ${o.orderNumber}`}>
                        <Eye size={15} aria-hidden="true" />
                      </button>
                      {canManage && o.status === 'DRAFT' && (
                        <>
                          <button className="button" type="button" onClick={() => openEdit(o)} title="Edit draft" aria-label={`Edit ${o.orderNumber}`}>
                            <Pencil size={15} aria-hidden="true" />
                          </button>
                          <button className="button" type="button" onClick={() => orderAction(o, 'confirm')} title="Confirm & reserve stock" aria-label={`Confirm ${o.orderNumber}`}>
                            <CheckCircle size={15} aria-hidden="true" />
                          </button>
                        </>
                      )}
                      {canManage && (o.status === 'CONFIRMED' || o.status === 'PARTIALLY_SHIPPED') && (
                        <button className="button" type="button" onClick={() => openShipModal(o)} title="Ship items" aria-label={`Ship ${o.orderNumber}`}>
                          <Truck size={15} aria-hidden="true" />
                        </button>
                      )}
                      {canManage && o.status === 'SHIPPED' && (
                        <button className="button" type="button" onClick={() => orderAction(o, 'deliver')} title="Mark delivered" aria-label={`Deliver ${o.orderNumber}`}>
                          <PackageCheck size={15} aria-hidden="true" />
                        </button>
                      )}
                      {canManage && (o.status === 'DRAFT' || o.status === 'CONFIRMED' || o.status === 'PARTIALLY_SHIPPED') && (
                        <button className="button" type="button" onClick={() => orderAction(o, 'cancel')} title="Cancel order" aria-label={`Cancel ${o.orderNumber}`}>
                          <Ban size={15} aria-hidden="true" />
                        </button>
                      )}
                    </div>
                  </td>
                </tr>
              ))}
              {orders.length === 0 && <tr><td colSpan={8}>No sales orders found.</td></tr>}
            </tbody>
          </table>
        </div>
        <p className="muted"><ShoppingCart size={15} aria-hidden="true" /> {orders.length} order(s)</p>
      </div>

      {viewing && (
        <div className="modal-backdrop">
          <section className="panel modal-dialog wide" role="dialog" aria-modal="true" aria-labelledby="so-view-title">
            <div className="modal-heading">
              <div>
                <p className="eyebrow">SALES ORDER DETAIL</p>
                <h2 id="so-view-title">{viewing.orderNumber} · {viewing.customerName}</h2>
              </div>
              <div className="actions">
                <button className="button" type="button" onClick={() => exportFile(`${API}/${viewing.id}/export/pdf`, `${viewing.orderNumber}.pdf`)}>
                  <Download size={15} aria-hidden="true" /> PDF
                </button>
                <button className="button" type="button" onClick={() => exportFile(`${API}/${viewing.id}/export/excel`, `${viewing.orderNumber}.xlsx`)}>
                  <Download size={15} aria-hidden="true" /> Excel
                </button>
                <button className="button" type="button" onClick={() => setViewing(null)} aria-label="Close"><X size={17} aria-hidden="true" /></button>
              </div>
            </div>
            <dl className="site-fields">
              <div><dt>Status</dt><dd><span className={`status status-${viewing.status.toLowerCase()}`}>{viewing.status.replaceAll('_', ' ')}</span></dd></div>
              <div><dt>Warehouse</dt><dd>{viewing.warehouseName}</dd></div>
              <div><dt>Salesperson</dt><dd>{viewing.salespersonName}</dd></div>
              <div><dt>Order Date</dt><dd>{formatDate(viewing.orderDate)}</dd></div>
              <div><dt>Expected Delivery</dt><dd>{formatDate(viewing.expectedDeliveryDate)}</dd></div>
              <div><dt>Order Total</dt><dd><strong>{formatMoney(viewing.totalAmount)}</strong></dd></div>
              <div><dt>Shipping Address</dt><dd>{viewing.shippingAddress || '—'}</dd></div>
            </dl>
            <div className="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th>SKU</th><th>Material</th><th className="numeric">Ordered</th><th className="numeric">Shipped</th>
                    <th className="numeric">Remaining</th><th className="numeric">Unit Price</th><th className="numeric">Total</th>
                  </tr>
                </thead>
                <tbody>
                  {viewing.items.map((item) => (
                    <tr key={item.id}>
                      <td><strong>{item.sku}</strong></td>
                      <td>{item.productName}<small>{item.inventoryUnit}</small></td>
                      <td className="numeric">{item.quantity}</td>
                      <td className="numeric">{item.fulfilledQuantity}</td>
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

      {shippingOrder && (
        <div className="modal-backdrop">
          <section className="panel modal-dialog wide" role="dialog" aria-modal="true" aria-labelledby="so-ship-title">
            <div className="modal-heading">
              <h2 id="so-ship-title">Ship Items · {shippingOrder.orderNumber}</h2>
              <button className="button" type="button" onClick={() => setShippingOrder(null)} aria-label="Close"><X size={17} aria-hidden="true" /></button>
            </div>
            <form onSubmit={submitShipment}>
              <label className="field">
                <span>Carrier / Dispatch Reference</span>
                <input maxLength={120} value={shipReference} onChange={(e) => setShipReference(e.target.value)} placeholder="e.g. AWB-98431" />
              </label>
              <div className="table-wrap">
                <table>
                  <thead>
                    <tr><th>SKU</th><th>Material</th><th className="numeric">Remaining</th><th>Ship Now</th></tr>
                  </thead>
                  <tbody>
                    {shippingOrder.items.filter((i) => i.remainingQuantity > 0).map((item) => (
                      <tr key={item.id}>
                        <td><strong>{item.sku}</strong></td>
                        <td>{item.productName} ({item.inventoryUnit})</td>
                        <td className="numeric">{item.remainingQuantity}</td>
                        <td>
                          <input type="number" min="0" max={item.remainingQuantity}
                            step={item.inventoryUnit === 'each' ? '1' : '0.001'}
                            value={shipQuantities[item.id] ?? '0'}
                            onChange={(e) => setShipQuantities((q) => ({ ...q, [item.id]: e.target.value }))} />
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              {actionError && <Feedback error={actionError} />}
              <div className="actions end">
                <button className="button" type="button" onClick={() => setShippingOrder(null)}>Cancel</button>
                <button className="button primary" disabled={saving}>{saving ? 'Shipping…' : 'Confirm Shipment'}</button>
              </div>
            </form>
          </section>
        </div>
      )}

      {showForm && canManage && (
        <div className="modal-backdrop">
          <section className="panel modal-dialog wide" role="dialog" aria-modal="true" aria-labelledby="so-form-title">
            <div className="modal-heading">
              <h2 id="so-form-title">{editing ? `Edit ${editing.orderNumber}` : 'Create Sales Order'}</h2>
              <button className="button" type="button" onClick={() => setShowForm(false)} aria-label="Close"><X size={17} aria-hidden="true" /></button>
            </div>
            <form onSubmit={saveOrder}>
              <div className="form-grid">
                <label className="field">
                  <span>Customer</span>
                  <select required value={customerId} onChange={(e) => handleCustomerChange(e.target.value)}>
                    <option value="">Select active customer</option>
                    {(customers ?? []).filter((c) => c.status === 'ACTIVE' || String(c.id) === customerId).map((c) => (
                      <option key={c.id} value={c.id}>{c.code} · {c.companyName}</option>
                    ))}
                  </select>
                </label>
                <label className="field">
                  <span>Fulfillment Warehouse</span>
                  <select required value={warehouseId} onChange={(e) => setWarehouseId(e.target.value)}>
                    <option value="">Select warehouse</option>
                    {(warehouses ?? []).map((w) => <option key={w.id} value={w.id}>{w.code} · {w.name}</option>)}
                  </select>
                </label>
                <label className="field">
                  <span>Order Date</span>
                  <input required type="date" value={orderDate} onChange={(e) => setOrderDate(e.target.value)} />
                </label>
                <label className="field">
                  <span>Expected Delivery Date</span>
                  <input type="date" value={expectedDeliveryDate} onChange={(e) => setExpectedDeliveryDate(e.target.value)} />
                </label>
                <label className="field">
                  <span>Salesperson</span>
                  <select value={salespersonSubject} onChange={(e) => setSalespersonSubject(e.target.value)}>
                    <option value="">Current user</option>
                    {(employees ?? []).map((emp) => (
                      <option key={emp.subject} value={emp.subject}>{emp.fullName} ({emp.department})</option>
                    ))}
                  </select>
                </label>
                <label className="field">
                  <span>Shipping Address</span>
                  <input maxLength={240} value={shippingAddress} onChange={(e) => setShippingAddress(e.target.value)} />
                </label>
                <label className="field full">
                  <span>Notes</span>
                  <input maxLength={500} value={notes} onChange={(e) => setNotes(e.target.value)} />
                </label>
              </div>

              <div className="toolbar">
                <label className="search-field">
                  <Search size={16} aria-hidden="true" />
                  <input value={variantSearch} onChange={(e) => setVariantSearch(e.target.value)} placeholder="Filter products…" />
                </label>
                <button className="button" type="button" onClick={() => setLines((l) => [...l, { ...emptyLine }])}>
                  <Plus size={15} aria-hidden="true" /> Add Item
                </button>
              </div>

              {lines.map((line, index) => {
                const cached = cachedVariants[Number(line.variantId)];
                const options = [...(variants ?? []), ...(cached && !variants?.some((v) => v.id === cached.id) ? [cached] : [])];
                return (
                  <div className="panel" key={index}>
                    <div className="toolbar">
                      <strong>Item {index + 1}</strong>
                      {lines.length > 1 && (
                        <button className="button" type="button" onClick={() => setLines((prev) => prev.filter((_, i) => i !== index))}>
                          <X size={15} aria-hidden="true" />
                        </button>
                      )}
                    </div>
                    <div className="form-grid" style={{ padding: '0 16px 14px' }}>
                      <label className="field full">
                        <span>Product Variant</span>
                        <select required value={line.variantId} onChange={(e) => selectVariant(index, e.target.value)}>
                          <option value="">Select product</option>
                          {options.map((v) => (
                            <option key={v.id} value={v.id}>
                              {v.sku} · {v.productName} (Avail: {v.availableStock} {v.inventoryUnit})
                            </option>
                          ))}
                        </select>
                      </label>
                      <label className="field">
                        <span>Quantity</span>
                        <input required type="number" min="0.001" step="0.001" value={line.quantity}
                          onChange={(e) => updateLine(index, 'quantity', e.target.value)} />
                      </label>
                      <label className="field">
                        <span>Unit Price (₹)</span>
                        <input required type="number" min="0.01" step="0.01" value={line.unitPrice}
                          onChange={(e) => updateLine(index, 'unitPrice', e.target.value)} />
                      </label>
                      <label className="field">
                        <span>Discount (%)</span>
                        <input type="number" min="0" max="100" step="0.01" value={line.discountPercent}
                          onChange={(e) => updateLine(index, 'discountPercent', e.target.value)} />
                      </label>
                      <label className="field">
                        <span>Tax (%)</span>
                        <input type="number" min="0" max="100" step="0.01" value={line.taxPercent}
                          onChange={(e) => updateLine(index, 'taxPercent', e.target.value)} />
                      </label>
                    </div>
                  </div>
                );
              })}

              <div className="toolbar">
                <strong>Estimated Order Total</strong>
                <strong>{formatMoney(estimatedTotal)}</strong>
              </div>
              {actionError && <Feedback error={actionError} />}
              <div className="actions end">
                <button className="button" type="button" onClick={() => setShowForm(false)}>Cancel</button>
                <button className="button primary" disabled={saving}>{saving ? 'Saving…' : editing ? 'Save Draft' : 'Create Sales Order'}</button>
              </div>
            </form>
          </section>
        </div>
      )}
    </section>
  );
}
