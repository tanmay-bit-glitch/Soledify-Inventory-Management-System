import { useContext, useState, type FormEvent } from 'react';
import { Plus, Search, RefreshCw, Eye, Download, CheckCircle, Ban, X, ClipboardCheck } from 'lucide-react';
import { AccessContext, queryPath, request, useResource } from '../warehouse/api';
import { Feedback, Loading } from '../warehouse/ui';
import { downloadExport, formatDate, formatMoney } from '../shared/exportDownload';

type GrnLine = {
  id: number;
  poItemId: number;
  variantId: number;
  sku: string;
  productName: string;
  inventoryUnit: string;
  orderedQuantity: number;
  receivedQuantity: number;
  damagedQuantity: number;
  rejectedQuantity: number;
  unitPrice: number;
  lineTotal: number;
  remarks: string | null;
};

type Grn = {
  id: number;
  grnNumber: string;
  purchaseOrderId: number;
  poNumber: string;
  warehouseId: number;
  warehouseCode: string;
  warehouseName: string;
  locationId: number;
  binCode: string;
  supplierId: number;
  supplierName: string;
  supplierInvoiceNo: string | null;
  receivedDate: string;
  status: 'DRAFT' | 'POSTED' | 'CANCELLED';
  notes: string | null;
  receivedBy: string;
  postedBy: string | null;
  postedAt: string | null;
  createdAt: string;
  totalAcceptedValue: number;
  items: GrnLine[];
};

type PendingPo = {
  id: number;
  poNumber: string;
  supplierId: number;
  supplierName: string;
  warehouseId: number | null;
  status: string;
  expectedDeliveryDate: string | null;
  totalAmount: number;
  items: {
    poItemId: number;
    variantId: number;
    sku: string;
    productName: string;
    inventoryUnit: string;
    orderedQuantity: number;
    receivedQuantity: number;
    remainingQuantity: number;
    unitPrice: number;
  }[];
};

type WarehouseWithBins = {
  id: number;
  code: string;
  name: string;
  bins: { id: number; code: string; name: string }[];
};

type DraftGrnLine = {
  poItemId: number;
  sku: string;
  productName: string;
  unit: string;
  remainingQuantity: number;
  receivedQuantity: string;
  damagedQuantity: string;
  rejectedQuantity: string;
  remarks: string;
};

const API = '/api/grns';

export default function GoodsReceipts({ canManage }: { canManage: boolean }) {
  const token = useContext(AccessContext);
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState('');

  const { value: grns, error, reload } = useResource<Grn[]>(
    queryPath(API, { search, status: statusFilter }),
  );
  const { value: pendingPos, reload: reloadPending } = useResource<PendingPo[]>(
    canManage ? `${API}/pending-orders` : null,
  );
  const { value: warehouses } = useResource<WarehouseWithBins[]>(
    canManage ? `${API}/warehouses` : null,
  );

  const [viewing, setViewing] = useState<Grn | null>(null);
  const [showCreate, setShowCreate] = useState(false);
  const [selectedPoId, setSelectedPoId] = useState('');
  const [warehouseId, setWarehouseId] = useState('');
  const [locationId, setLocationId] = useState('');
  const [supplierInvoiceNo, setSupplierInvoiceNo] = useState('');
  const [receivedDate, setReceivedDate] = useState(new Date().toISOString().slice(0, 10));
  const [notes, setNotes] = useState('');
  const [postImmediately, setPostImmediately] = useState(true);
  const [draftLines, setDraftLines] = useState<DraftGrnLine[]>([]);
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState('');
  const [actionError, setActionError] = useState<Error>();

  function openCreate() {
    setSelectedPoId('');
    setWarehouseId('');
    setLocationId('');
    setSupplierInvoiceNo('');
    setReceivedDate(new Date().toISOString().slice(0, 10));
    setNotes('');
    setPostImmediately(true);
    setDraftLines([]);
    setActionError(undefined);
    setMessage('');
    reloadPending();
    setShowCreate(true);
  }

  function handleSelectPo(poIdStr: string) {
    setSelectedPoId(poIdStr);
    const po = pendingPos?.find((item) => String(item.id) === poIdStr);
    if (!po) {
      setDraftLines([]);
      return;
    }
    const targetWh = po.warehouseId ? String(po.warehouseId) : (warehouses?.[0] ? String(warehouses[0].id) : '');
    setWarehouseId(targetWh);
    const wh = warehouses?.find((w) => String(w.id) === targetWh);
    setLocationId(wh?.bins[0] ? String(wh.bins[0].id) : '');
    setDraftLines(
      po.items.map((line) => ({
        poItemId: line.poItemId,
        sku: line.sku,
        productName: line.productName,
        unit: line.inventoryUnit,
        remainingQuantity: line.remainingQuantity,
        receivedQuantity: String(line.remainingQuantity),
        damagedQuantity: '0',
        rejectedQuantity: '0',
        remarks: '',
      })),
    );
  }

  function handleWarehouseChange(whStr: string) {
    setWarehouseId(whStr);
    const wh = warehouses?.find((w) => String(w.id) === whStr);
    setLocationId(wh?.bins[0] ? String(wh.bins[0].id) : '');
  }

  function updateDraftLine(index: number, field: keyof DraftGrnLine, value: string) {
    setDraftLines((prev) => prev.map((line, i) => (i === index ? { ...line, [field]: value } : line)));
  }

  async function submitGrn(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setActionError(undefined);
    setMessage('');

    const items = draftLines
      .map((line) => ({
        poItemId: line.poItemId,
        receivedQuantity: Number(line.receivedQuantity) || 0,
        damagedQuantity: Number(line.damagedQuantity) || 0,
        rejectedQuantity: Number(line.rejectedQuantity) || 0,
        remarks: line.remarks.trim() || null,
      }))
      .filter((line) => line.receivedQuantity + line.damagedQuantity + line.rejectedQuantity > 0);

    if (!selectedPoId || !warehouseId || !locationId || items.length === 0) {
      setActionError(new Error('Select a PO, receiving warehouse/bin, and enter at least one quantity.'));
      return;
    }

    setSaving(true);
    try {
      const created = await request<Grn>(API, token, {
        method: 'POST',
        body: JSON.stringify({
          purchaseOrderId: Number(selectedPoId),
          warehouseId: Number(warehouseId),
          locationId: Number(locationId),
          supplierInvoiceNo: supplierInvoiceNo.trim() || null,
          receivedDate,
          notes: notes.trim() || null,
          postImmediately,
          items,
        }),
      });
      setShowCreate(false);
      setMessage(`${created.grnNumber} recorded (${created.status}).`);
      reload();
      reloadPending();
    } catch (failure) {
      setActionError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  async function grnAction(grn: Grn, action: 'post' | 'cancel') {
    if (!window.confirm(`${action === 'post' ? 'Post stock for' : 'Cancel'} ${grn.grnNumber}?`)) return;
    setActionError(undefined);
    setMessage('');
    try {
      const updated = await request<Grn>(`${API}/${grn.id}/${action}`, token, { method: 'POST' });
      setMessage(`${updated.grnNumber} ${action === 'post' ? 'posted to inventory' : 'cancelled'}.`);
      if (viewing?.id === grn.id) setViewing(updated);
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

  const selectedWarehouse = warehouses?.find((w) => String(w.id) === warehouseId);

  if (error) return <Feedback error={error} retry={reload} />;
  if (!grns) return <Loading>Loading goods receipt notes…</Loading>;

  return (
    <section>
      <div className="page-heading">
        <div>
          <p className="eyebrow">INBOUND RECEIVING</p>
          <h1>Goods Receipt Notes (GRN)</h1>
          <p>Inspect supplier deliveries, update purchase orders, and post stock to warehouse bins.</p>
        </div>
        <div className="actions">
          <button className="button" type="button"
            onClick={() => exportFile(queryPath(`${API}/export/excel`, { search, status: statusFilter }), 'grn-register.xlsx')}>
            <Download size={16} aria-hidden="true" /> Export Excel
          </button>
          {canManage && (
            <button className="button primary" type="button" onClick={openCreate}>
              <Plus size={17} aria-hidden="true" /> Record GRN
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
                placeholder="Search GRN, PO, supplier, invoice…" aria-label="Search GRNs" />
            </label>
            <select aria-label="GRN status" value={statusFilter} onChange={(e) => setStatusFilter(e.target.value)}>
              <option value="">All statuses</option>
              <option value="POSTED">Posted</option>
              <option value="DRAFT">Draft</option>
              <option value="CANCELLED">Cancelled</option>
            </select>
          </div>
          <button className="button" type="button" onClick={reload}>
            <RefreshCw size={16} aria-hidden="true" /> Refresh
          </button>
        </div>

        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>GRN</th>
                <th>PO</th>
                <th>Supplier</th>
                <th>Warehouse / Bin</th>
                <th>Received Date</th>
                <th className="numeric">Accepted Value</th>
                <th>Status</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              {grns.map((grn) => (
                <tr key={grn.id}>
                  <td>
                    <button type="button" className="cell-link text-button" onClick={() => setViewing(grn)}>
                      {grn.grnNumber}
                    </button>
                    {grn.supplierInvoiceNo && <small>Inv: {grn.supplierInvoiceNo}</small>}
                  </td>
                  <td>{grn.poNumber}</td>
                  <td>{grn.supplierName}</td>
                  <td>{grn.warehouseCode} · {grn.binCode}</td>
                  <td>{formatDate(grn.receivedDate)}</td>
                  <td className="numeric">{formatMoney(grn.totalAcceptedValue)}</td>
                  <td><span className={`status status-${grn.status.toLowerCase()}`}>{grn.status}</span></td>
                  <td>
                    <div className="actions">
                      <button className="button" type="button" onClick={() => setViewing(grn)} title="View GRN"
                        aria-label={`View ${grn.grnNumber}`}>
                        <Eye size={15} aria-hidden="true" />
                      </button>
                      {canManage && grn.status === 'DRAFT' && (
                        <>
                          <button className="button" type="button" onClick={() => grnAction(grn, 'post')} title="Post to inventory"
                            aria-label={`Post ${grn.grnNumber}`}>
                            <CheckCircle size={15} aria-hidden="true" />
                          </button>
                          <button className="button" type="button" onClick={() => grnAction(grn, 'cancel')} title="Cancel draft"
                            aria-label={`Cancel ${grn.grnNumber}`}>
                            <Ban size={15} aria-hidden="true" />
                          </button>
                        </>
                      )}
                    </div>
                  </td>
                </tr>
              ))}
              {grns.length === 0 && <tr><td colSpan={8}>No goods receipt notes found.</td></tr>}
            </tbody>
          </table>
        </div>
        <p className="muted"><ClipboardCheck size={15} aria-hidden="true" /> {grns.length} GRN(s)</p>
      </div>

      {viewing && (
        <div className="modal-backdrop">
          <section className="panel modal-dialog wide" role="dialog" aria-modal="true" aria-labelledby="grn-view-title">
            <div className="modal-heading">
              <div>
                <p className="eyebrow">{viewing.poNumber}</p>
                <h2 id="grn-view-title">{viewing.grnNumber} · {viewing.supplierName}</h2>
              </div>
              <div className="actions">
                <button className="button" type="button" onClick={() => exportFile(`${API}/${viewing.id}/export/pdf`, `${viewing.grnNumber}.pdf`)}>
                  <Download size={15} aria-hidden="true" /> PDF
                </button>
                <button className="button" type="button" onClick={() => exportFile(`${API}/${viewing.id}/export/excel`, `${viewing.grnNumber}.xlsx`)}>
                  <Download size={15} aria-hidden="true" /> Excel
                </button>
                <button className="button" type="button" onClick={() => setViewing(null)} aria-label="Close">
                  <X size={17} aria-hidden="true" />
                </button>
              </div>
            </div>
            <dl className="site-fields">
              <div><dt>Status</dt><dd><span className={`status status-${viewing.status.toLowerCase()}`}>{viewing.status}</span></dd></div>
              <div><dt>Warehouse &amp; Bin</dt><dd>{viewing.warehouseName} ({viewing.binCode})</dd></div>
              <div><dt>Received Date</dt><dd>{formatDate(viewing.receivedDate)}</dd></div>
              <div><dt>Supplier Invoice</dt><dd>{viewing.supplierInvoiceNo || '—'}</dd></div>
              <div><dt>Received By</dt><dd>{viewing.receivedBy}</dd></div>
              <div><dt>Accepted Stock Value</dt><dd><strong>{formatMoney(viewing.totalAcceptedValue)}</strong></dd></div>
            </dl>
            {viewing.notes && <p className="muted">Notes: {viewing.notes}</p>}
            <div className="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th>SKU</th>
                    <th>Material</th>
                    <th className="numeric">Ordered</th>
                    <th className="numeric">Good</th>
                    <th className="numeric">Damaged</th>
                    <th className="numeric">Rejected</th>
                    <th className="numeric">Accepted Value</th>
                  </tr>
                </thead>
                <tbody>
                  {viewing.items.map((line) => (
                    <tr key={line.id}>
                      <td><strong>{line.sku}</strong></td>
                      <td>{line.productName}<small>{line.remarks || line.inventoryUnit}</small></td>
                      <td className="numeric">{line.orderedQuantity}</td>
                      <td className="numeric">{line.receivedQuantity}</td>
                      <td className="numeric">{line.damagedQuantity}</td>
                      <td className="numeric">{line.rejectedQuantity}</td>
                      <td className="numeric">{formatMoney(line.lineTotal)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </section>
        </div>
      )}

      {showCreate && canManage && (
        <div className="modal-backdrop">
          <section className="panel modal-dialog wide" role="dialog" aria-modal="true" aria-labelledby="grn-create-title">
            <div className="modal-heading">
              <div>
                <p className="eyebrow">INBOUND RECEIVING</p>
                <h2 id="grn-create-title">Record Goods Receipt Note</h2>
              </div>
              <button className="button" type="button" onClick={() => setShowCreate(false)} aria-label="Close">
                <X size={17} aria-hidden="true" />
              </button>
            </div>
            <form onSubmit={submitGrn}>
              <div className="form-grid">
                <label className="field full">
                  <span>Purchase Order (Approved or Partially Received)</span>
                  <select required value={selectedPoId} onChange={(e) => handleSelectPo(e.target.value)}>
                    <option value="">Select open purchase order</option>
                    {(pendingPos ?? []).map((po) => (
                      <option key={po.id} value={po.id}>
                        {po.poNumber} · {po.supplierName} ({po.status.replaceAll('_', ' ')})
                      </option>
                    ))}
                  </select>
                </label>
                <label className="field">
                  <span>Receiving Warehouse</span>
                  <select required value={warehouseId} onChange={(e) => handleWarehouseChange(e.target.value)}>
                    <option value="">Select warehouse</option>
                    {(warehouses ?? []).map((w) => (
                      <option key={w.id} value={w.id}>{w.code} · {w.name}</option>
                    ))}
                  </select>
                </label>
                <label className="field">
                  <span>Receiving Bin</span>
                  <select required value={locationId} onChange={(e) => setLocationId(e.target.value)}>
                    <option value="">Select bin</option>
                    {(selectedWarehouse?.bins ?? []).map((b) => (
                      <option key={b.id} value={b.id}>{b.code} · {b.name}</option>
                    ))}
                  </select>
                </label>
                <label className="field">
                  <span>Received Date</span>
                  <input required type="date" value={receivedDate} onChange={(e) => setReceivedDate(e.target.value)} />
                </label>
                <label className="field">
                  <span>Supplier Invoice / Challan No</span>
                  <input maxLength={80} value={supplierInvoiceNo} onChange={(e) => setSupplierInvoiceNo(e.target.value)} />
                </label>
                <label className="field full">
                  <span>Inspection Notes</span>
                  <input maxLength={500} value={notes} onChange={(e) => setNotes(e.target.value)} />
                </label>
              </div>

              {draftLines.length > 0 && (
                <div className="table-wrap">
                  <table>
                    <thead>
                      <tr>
                        <th>Material</th>
                        <th className="numeric">Open Qty</th>
                        <th>Good Qty</th>
                        <th>Damaged Qty</th>
                        <th>Rejected Qty</th>
                        <th>Remarks</th>
                      </tr>
                    </thead>
                    <tbody>
                      {draftLines.map((line, index) => (
                        <tr key={line.poItemId}>
                          <td><strong>{line.sku}</strong><small>{line.productName} ({line.unit})</small></td>
                          <td className="numeric">{line.remainingQuantity}</td>
                          <td>
                            <input type="number" min="0" step={line.unit === 'each' ? '1' : '0.001'}
                              value={line.receivedQuantity}
                              onChange={(e) => updateDraftLine(index, 'receivedQuantity', e.target.value)} />
                          </td>
                          <td>
                            <input type="number" min="0" step={line.unit === 'each' ? '1' : '0.001'}
                              value={line.damagedQuantity}
                              onChange={(e) => updateDraftLine(index, 'damagedQuantity', e.target.value)} />
                          </td>
                          <td>
                            <input type="number" min="0" step={line.unit === 'each' ? '1' : '0.001'}
                              value={line.rejectedQuantity}
                              onChange={(e) => updateDraftLine(index, 'rejectedQuantity', e.target.value)} />
                          </td>
                          <td>
                            <input maxLength={240} value={line.remarks}
                              onChange={(e) => updateDraftLine(index, 'remarks', e.target.value)} placeholder="Optional" />
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}

              <label className="checkbox">
                <input type="checkbox" checked={postImmediately} onChange={(e) => setPostImmediately(e.target.checked)} />
                Post receipt to warehouse inventory immediately
              </label>

              {actionError && <Feedback error={actionError} />}
              <div className="actions end">
                <button className="button" type="button" onClick={() => setShowCreate(false)}>Cancel</button>
                <button className="button primary" disabled={saving || draftLines.length === 0}>
                  {saving ? 'Saving…' : postImmediately ? 'Record & Post GRN' : 'Save Draft GRN'}
                </button>
              </div>
            </form>
          </section>
        </div>
      )}
    </section>
  );
}
