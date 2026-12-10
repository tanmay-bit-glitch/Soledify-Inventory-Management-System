import { useContext, useState, type FormEvent } from 'react';
import {
  Plus, Search, Pencil, Send, CheckCircle, XCircle, ArrowRightLeft,
  RefreshCw, Eye, Download, X, FileSpreadsheet,
} from 'lucide-react';
import { AccessContext, queryPath, request, useResource } from '../warehouse/api';
import { Feedback, Loading } from '../warehouse/ui';
import { downloadExport, formatDate, formatMoney } from '../shared/exportDownload';

type CustomerOption = { id: number; code: string; companyName: string; address: string; status: string };
type WarehouseOption = { id: number; code: string; name: string };
type Variant = {
  id: number;
  sku: string;
  productName: string;
  inventoryUnit: string;
  suggestedPrice: number;
  availableStock: number;
};

type QuoteLine = {
  id: number;
  variantId: number;
  sku: string;
  productName: string;
  inventoryUnit: string;
  quantity: number;
  unitPrice: number;
  discountPercent: number;
  taxPercent: number;
  lineTotal: number;
};

type Quotation = {
  id: number;
  quoteNumber: string;
  customerId: number;
  customerCode: string;
  customerName: string;
  warehouseId: number | null;
  warehouseName: string | null;
  status: 'DRAFT' | 'SENT' | 'ACCEPTED' | 'REJECTED' | 'EXPIRED' | 'CONVERTED';
  validUntil: string;
  subtotal: number;
  discountAmount: number;
  taxAmount: number;
  totalAmount: number;
  notes: string | null;
  createdBy: string;
  createdAt: string;
  items: QuoteLine[];
};

type DraftLine = {
  variantId: string;
  quantity: string;
  unitPrice: string;
  discountPercent: string;
  taxPercent: string;
};

const API = '/api/quotations';
const emptyLine: DraftLine = { variantId: '', quantity: '1', unitPrice: '100', discountPercent: '0', taxPercent: '18' };

export default function Quotations({ canManage }: { canManage: boolean }) {
  const token = useContext(AccessContext);
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState('');

  const { value: quotes, error, reload } = useResource<Quotation[]>(
    queryPath(API, { search, status: statusFilter }),
  );
  const { value: customers } = useResource<CustomerOption[]>(`${API}/customers`);
  const { value: warehouses } = useResource<WarehouseOption[]>(`${API}/warehouses`);

  const [showForm, setShowForm] = useState(false);
  const [editing, setEditing] = useState<Quotation | null>(null);
  const [viewing, setViewing] = useState<Quotation | null>(null);
  const [converting, setConverting] = useState<Quotation | null>(null);
  const [convertWarehouseId, setConvertWarehouseId] = useState('');
  const [convertExpectedDate, setConvertExpectedDate] = useState('');

  const [customerId, setCustomerId] = useState('');
  const [warehouseId, setWarehouseId] = useState('');
  const [validUntil, setValidUntil] = useState('');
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
    const defValid = new Date(Date.now() + 15 * 86400000).toISOString().slice(0, 10);
    setEditing(null);
    setCustomerId('');
    setWarehouseId(warehouses?.[0] ? String(warehouses[0].id) : '');
    setValidUntil(defValid);
    setNotes('');
    setLines([{ ...emptyLine }]);
    setVariantSearch('');
    setCachedVariants({});
    setActionError(undefined);
    setMessage('');
    setShowForm(true);
  }

  function openEdit(quote: Quotation) {
    const cache: Record<number, Variant> = {};
    quote.items.forEach((item) => {
      cache[item.variantId] = {
        id: item.variantId,
        sku: item.sku,
        productName: item.productName,
        inventoryUnit: item.inventoryUnit,
        suggestedPrice: item.unitPrice,
        availableStock: 0,
      };
    });
    setEditing(quote);
    setCustomerId(String(quote.customerId));
    setWarehouseId(quote.warehouseId ? String(quote.warehouseId) : '');
    setValidUntil(quote.validUntil);
    setNotes(quote.notes ?? '');
    setLines(
      quote.items.map((i) => ({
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

  const estimated = lines.reduce(
    (acc, l) => {
      const q = Number(l.quantity) || 0;
      const p = Number(l.unitPrice) || 0;
      const d = Number(l.discountPercent) || 0;
      const t = Number(l.taxPercent) || 0;
      const gross = q * p;
      const disc = gross * (d / 100);
      const net = gross - disc;
      const tax = net * (t / 100);
      return { subtotal: acc.subtotal + gross, discount: acc.discount + disc, tax: acc.tax + tax, total: acc.total + net + tax };
    },
    { subtotal: 0, discount: 0, tax: 0, total: 0 },
  );

  async function saveQuote(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setActionError(undefined);
    setMessage('');
    const variantIds = lines.map((l) => Number(l.variantId));
    if (new Set(variantIds).size !== variantIds.length) {
      setActionError(new Error('Each product variant can appear only once.'));
      return;
    }
    setSaving(true);
    try {
      const payload = {
        customerId: Number(customerId),
        warehouseId: warehouseId ? Number(warehouseId) : null,
        validUntil,
        notes: notes.trim() || null,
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
      await request<Quotation>(url, token, { method, body: JSON.stringify(payload) });
      setShowForm(false);
      setMessage(editing ? 'Quotation updated.' : 'Quotation draft created.');
      reload();
    } catch (failure) {
      setActionError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  async function quoteAction(quote: Quotation, action: 'send' | 'accept' | 'reject') {
    if (!window.confirm(`Mark ${quote.quoteNumber} as ${action.toUpperCase()}?`)) return;
    setActionError(undefined);
    setMessage('');
    try {
      const updated = await request<Quotation>(`${API}/${quote.id}/${action}`, token, { method: 'POST' });
      setMessage(`${updated.quoteNumber} is now ${updated.status}.`);
      if (viewing?.id === quote.id) setViewing(updated);
      reload();
    } catch (failure) {
      setActionError(failure as Error);
    }
  }

  async function submitConvert(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!converting) return;
    setSaving(true);
    setActionError(undefined);
    try {
      const so = await request<{ orderNumber: string }>(`${API}/${converting.id}/convert`, token, {
        method: 'POST',
        body: JSON.stringify({
          warehouseId: convertWarehouseId ? Number(convertWarehouseId) : null,
          expectedDeliveryDate: convertExpectedDate || null,
        }),
      });
      setConverting(null);
      setMessage(`Converted ${converting.quoteNumber} into Sales Order ${so.orderNumber}.`);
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
  if (!quotes) return <Loading>Loading quotations…</Loading>;

  return (
    <section>
      <div className="page-heading">
        <div>
          <p className="eyebrow">COMMERCIAL</p>
          <h1>Quotations</h1>
          <p>Prepare price proposals with discounts and taxes, then convert accepted quotes into sales orders.</p>
        </div>
        <div className="actions">
          <button className="button" type="button"
            onClick={() => exportFile(queryPath(`${API}/export/excel`, { search, status: statusFilter }), 'quotations.xlsx')}>
            <Download size={16} aria-hidden="true" /> Export Excel
          </button>
          {canManage && (
            <button className="button primary" type="button" onClick={openCreate}>
              <Plus size={17} aria-hidden="true" /> New Quotation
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
                placeholder="Search quote or customer…" aria-label="Search quotations" />
            </label>
            <select aria-label="Quotation status" value={statusFilter} onChange={(e) => setStatusFilter(e.target.value)}>
              <option value="">All statuses</option>
              {['DRAFT', 'SENT', 'ACCEPTED', 'REJECTED', 'CONVERTED', 'EXPIRED'].map((s) => (
                <option key={s} value={s}>{s}</option>
              ))}
            </select>
          </div>
          <button className="button" type="button" onClick={reload}><RefreshCw size={16} aria-hidden="true" /> Refresh</button>
        </div>

        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Quote</th>
                <th>Customer</th>
                <th>Warehouse</th>
                <th>Valid Until</th>
                <th className="numeric">Total</th>
                <th>Status</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              {quotes.map((q) => (
                <tr key={q.id}>
                  <td>
                    <button type="button" className="cell-link text-button" onClick={() => setViewing(q)}>{q.quoteNumber}</button>
                    <small>{q.items.length} line(s)</small>
                  </td>
                  <td>{q.customerName}<small>{q.customerCode}</small></td>
                  <td>{q.warehouseName ?? '—'}</td>
                  <td>{formatDate(q.validUntil)}</td>
                  <td className="numeric">{formatMoney(q.totalAmount)}</td>
                  <td><span className={`status status-${q.status.toLowerCase()}`}>{q.status}</span></td>
                  <td>
                    <div className="actions">
                      <button className="button" type="button" onClick={() => setViewing(q)} title="View quotation" aria-label={`View ${q.quoteNumber}`}>
                        <Eye size={15} aria-hidden="true" />
                      </button>
                      {canManage && q.status === 'DRAFT' && (
                        <>
                          <button className="button" type="button" onClick={() => openEdit(q)} title="Edit draft" aria-label={`Edit ${q.quoteNumber}`}>
                            <Pencil size={15} aria-hidden="true" />
                          </button>
                          <button className="button" type="button" onClick={() => quoteAction(q, 'send')} title="Send to customer" aria-label={`Send ${q.quoteNumber}`}>
                            <Send size={15} aria-hidden="true" />
                          </button>
                        </>
                      )}
                      {canManage && q.status === 'SENT' && (
                        <>
                          <button className="button" type="button" onClick={() => quoteAction(q, 'accept')} title="Mark accepted" aria-label={`Accept ${q.quoteNumber}`}>
                            <CheckCircle size={15} aria-hidden="true" />
                          </button>
                          <button className="button" type="button" onClick={() => quoteAction(q, 'reject')} title="Mark rejected" aria-label={`Reject ${q.quoteNumber}`}>
                            <XCircle size={15} aria-hidden="true" />
                          </button>
                        </>
                      )}
                      {canManage && (q.status === 'SENT' || q.status === 'ACCEPTED') && (
                        <button className="button" type="button" onClick={() => {
                          setConverting(q);
                          setConvertWarehouseId(q.warehouseId ? String(q.warehouseId) : (warehouses?.[0] ? String(warehouses[0].id) : ''));
                          setConvertExpectedDate('');
                        }} title="Convert to Sales Order" aria-label={`Convert ${q.quoteNumber}`}>
                          <ArrowRightLeft size={15} aria-hidden="true" />
                        </button>
                      )}
                    </div>
                  </td>
                </tr>
              ))}
              {quotes.length === 0 && <tr><td colSpan={7}>No quotations found.</td></tr>}
            </tbody>
          </table>
        </div>
        <p className="muted"><FileSpreadsheet size={15} aria-hidden="true" /> {quotes.length} quotation(s)</p>
      </div>

      {viewing && (
        <div className="modal-backdrop">
          <section className="panel modal-dialog wide" role="dialog" aria-modal="true" aria-labelledby="quote-view-title">
            <div className="modal-heading">
              <div>
                <p className="eyebrow">QUOTATION DETAIL</p>
                <h2 id="quote-view-title">{viewing.quoteNumber} · {viewing.customerName}</h2>
              </div>
              <div className="actions">
                <button className="button" type="button" onClick={() => exportFile(`${API}/${viewing.id}/export/pdf`, `${viewing.quoteNumber}.pdf`)}>
                  <Download size={15} aria-hidden="true" /> PDF
                </button>
                <button className="button" type="button" onClick={() => exportFile(`${API}/${viewing.id}/export/excel`, `${viewing.quoteNumber}.xlsx`)}>
                  <Download size={15} aria-hidden="true" /> Excel
                </button>
                <button className="button" type="button" onClick={() => setViewing(null)} aria-label="Close"><X size={17} aria-hidden="true" /></button>
              </div>
            </div>
            <dl className="site-fields">
              <div><dt>Status</dt><dd><span className={`status status-${viewing.status.toLowerCase()}`}>{viewing.status}</span></dd></div>
              <div><dt>Valid Until</dt><dd>{formatDate(viewing.validUntil)}</dd></div>
              <div><dt>Subtotal</dt><dd>{formatMoney(viewing.subtotal)}</dd></div>
              <div><dt>Discount</dt><dd>{formatMoney(viewing.discountAmount)}</dd></div>
              <div><dt>Tax</dt><dd>{formatMoney(viewing.taxAmount)}</dd></div>
              <div><dt>Grand Total</dt><dd><strong>{formatMoney(viewing.totalAmount)}</strong></dd></div>
            </dl>
            {viewing.notes && <p className="muted">Notes: {viewing.notes}</p>}
            <div className="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th>SKU</th><th>Material</th><th className="numeric">Qty</th><th className="numeric">Unit Price</th>
                    <th className="numeric">Disc %</th><th className="numeric">Tax %</th><th className="numeric">Line Total</th>
                  </tr>
                </thead>
                <tbody>
                  {viewing.items.map((item) => (
                    <tr key={item.id}>
                      <td><strong>{item.sku}</strong></td>
                      <td>{item.productName}<small>{item.inventoryUnit}</small></td>
                      <td className="numeric">{item.quantity}</td>
                      <td className="numeric">{formatMoney(item.unitPrice)}</td>
                      <td className="numeric">{item.discountPercent}%</td>
                      <td className="numeric">{item.taxPercent}%</td>
                      <td className="numeric">{formatMoney(item.lineTotal)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </section>
        </div>
      )}

      {converting && (
        <div className="modal-backdrop">
          <section className="panel modal-dialog" role="dialog" aria-modal="true" aria-labelledby="quote-convert-title">
            <div className="modal-heading">
              <h2 id="quote-convert-title">Convert {converting.quoteNumber} to Sales Order</h2>
              <button className="button" type="button" onClick={() => setConverting(null)} aria-label="Close"><X size={17} aria-hidden="true" /></button>
            </div>
            <form onSubmit={submitConvert}>
              <label className="field">
                <span>Fulfillment Warehouse</span>
                <select required value={convertWarehouseId} onChange={(e) => setConvertWarehouseId(e.target.value)}>
                  <option value="">Select warehouse</option>
                  {(warehouses ?? []).map((w) => <option key={w.id} value={w.id}>{w.code} · {w.name}</option>)}
                </select>
              </label>
              <label className="field">
                <span>Expected Delivery Date</span>
                <input type="date" value={convertExpectedDate} onChange={(e) => setConvertExpectedDate(e.target.value)} />
              </label>
              <div className="actions end">
                <button className="button" type="button" onClick={() => setConverting(null)}>Cancel</button>
                <button className="button primary" disabled={saving}>{saving ? 'Converting…' : 'Create Sales Order'}</button>
              </div>
            </form>
          </section>
        </div>
      )}

      {showForm && canManage && (
        <div className="modal-backdrop">
          <section className="panel modal-dialog wide" role="dialog" aria-modal="true" aria-labelledby="quote-form-title">
            <div className="modal-heading">
              <h2 id="quote-form-title">{editing ? `Edit ${editing.quoteNumber}` : 'Create Quotation'}</h2>
              <button className="button" type="button" onClick={() => setShowForm(false)} aria-label="Close"><X size={17} aria-hidden="true" /></button>
            </div>
            <form onSubmit={saveQuote}>
              <div className="form-grid">
                <label className="field">
                  <span>Customer</span>
                  <select required value={customerId} onChange={(e) => setCustomerId(e.target.value)}>
                    <option value="">Select active customer</option>
                    {(customers ?? []).filter((c) => c.status === 'ACTIVE' || String(c.id) === customerId).map((c) => (
                      <option key={c.id} value={c.id}>{c.code} · {c.companyName}</option>
                    ))}
                  </select>
                </label>
                <label className="field">
                  <span>Reference Warehouse (optional)</span>
                  <select value={warehouseId} onChange={(e) => setWarehouseId(e.target.value)}>
                    <option value="">All warehouses</option>
                    {(warehouses ?? []).map((w) => <option key={w.id} value={w.id}>{w.code} · {w.name}</option>)}
                  </select>
                </label>
                <label className="field">
                  <span>Valid Until</span>
                  <input required type="date" value={validUntil} onChange={(e) => setValidUntil(e.target.value)} />
                </label>
                <label className="field">
                  <span>Notes</span>
                  <input maxLength={500} value={notes} onChange={(e) => setNotes(e.target.value)} placeholder="Terms & validity notes" />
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
                      <strong>Line {index + 1}</strong>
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
                <span>Subtotal {formatMoney(estimated.subtotal)} · Disc {formatMoney(estimated.discount)} · Tax {formatMoney(estimated.tax)}</span>
                <strong>Grand Total: {formatMoney(estimated.total)}</strong>
              </div>
              {actionError && <Feedback error={actionError} />}
              <div className="actions end">
                <button className="button" type="button" onClick={() => setShowForm(false)}>Cancel</button>
                <button className="button primary" disabled={saving}>{saving ? 'Saving…' : editing ? 'Save Draft' : 'Create Quotation'}</button>
              </div>
            </form>
          </section>
        </div>
      )}
    </section>
  );
}
