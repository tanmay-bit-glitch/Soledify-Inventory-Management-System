import { useContext, useState, type FormEvent } from 'react';
import { Building2, CheckCircle, Download, MessageSquare, RefreshCw, X } from 'lucide-react';
import { AccessContext, queryPath, request, useResource } from '../warehouse/api';
import { Feedback, Loading } from '../warehouse/ui';
import { downloadExport, formatDate, formatMoney } from '../shared/exportDownload';

type PartnerOption = { id: number; code: string; name: string };
type PortalInteraction = {
  id: number;
  entityType: string;
  entityId: number;
  action: string;
  message: string;
  actor: string;
  createdAt: string;
};
type SupplierPo = {
  id: number;
  poNumber: string;
  status: string;
  warehouseName: string | null;
  totalAmount: number;
  expectedDeliveryDate: string | null;
  supplierAcknowledgedAt: string | null;
  supplierPromisedDate: string | null;
  supplierNotes: string | null;
  createdAt: string;
  items: { id: number; sku: string; productName: string; unit: string; quantity: number; receivedQuantity: number; unitPrice: number; lineTotal: number }[];
};
type SupplierDashboard = {
  scoped: boolean;
  suppliers: PartnerOption[];
  supplier: { id: number; companyName: string; contactPerson: string; email: string; phone: string; address: string; status: string };
  stats: { openOrders: number; completedOrders: number; totalGrns: number; totalOrderValue: number };
  purchaseOrders: SupplierPo[];
  grns: { id: number; grnNumber: string; poNumber: string; warehouseName: string; receivedDate: string; status: string; supplierInvoiceNo: string | null; totalAcceptedValue: number }[];
  interactions: PortalInteraction[];
};

const API = '/api/portal/supplier';

export default function SupplierPortal({ scopedSupplierId }: { scopedSupplierId: number | null }) {
  const token = useContext(AccessContext);
  const [selectedSupplierId, setSelectedSupplierId] = useState<string>(scopedSupplierId ? String(scopedSupplierId) : '');
  const [ackPo, setAckPo] = useState<SupplierPo | null>(null);
  const [promisedDate, setPromisedDate] = useState('');
  const [ackNote, setAckNote] = useState('');
  const [msgPo, setMsgPo] = useState<SupplierPo | null>(null);
  const [msgText, setMsgText] = useState('');
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState('');
  const [actionError, setActionError] = useState<Error>();

  const dashPath = queryPath(`${API}/dashboard`, { supplierId: selectedSupplierId || undefined });
  const { value: data, error, reload } = useResource<SupplierDashboard>(dashPath);

  async function submitAck(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!ackPo) return;
    setSaving(true);
    setActionError(undefined);
    setMessage('');
    try {
      const path = queryPath(`${API}/purchase-orders/${ackPo.id}/acknowledge`, {
        supplierId: data?.scoped ? undefined : data?.supplier.id,
      });
      await request(path, token, {
        method: 'POST',
        body: JSON.stringify({ promisedDeliveryDate: promisedDate, note: ackNote.trim() || null }),
      });
      setAckPo(null);
      setMessage(`Acknowledged ${ackPo.poNumber} with promised delivery ${promisedDate}.`);
      reload();
    } catch (failure) {
      setActionError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  async function submitNote(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!msgPo) return;
    setSaving(true);
    setActionError(undefined);
    setMessage('');
    try {
      const path = queryPath(`${API}/purchase-orders/${msgPo.id}/message`, {
        supplierId: data?.scoped ? undefined : data?.supplier.id,
      });
      await request(path, token, {
        method: 'POST',
        body: JSON.stringify({ message: msgText }),
      });
      setMsgPo(null);
      setMsgText('');
      setMessage(`Dispatch/status note sent for ${msgPo.poNumber}.`);
      reload();
    } catch (failure) {
      setActionError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  async function exportPoPdf(po: SupplierPo) {
    setActionError(undefined);
    try {
      const path = queryPath(`${API}/purchase-orders/${po.id}/export/pdf`, {
        supplierId: data?.scoped ? undefined : data?.supplier.id,
      });
      await downloadExport(path, token, `supplier-${po.poNumber}.pdf`);
    } catch (failure) {
      setActionError(failure as Error);
    }
  }

  if (error) return <Feedback error={error} retry={reload} />;
  if (!data) return <Loading>Loading Supplier Portal…</Loading>;

  return (
    <section>
      <div className="page-heading">
        <div>
          <p className="eyebrow">EXTERNAL PARTNER PORTAL</p>
          <h1>Supplier Portal</h1>
          <p>Review assigned purchase orders, confirm promised delivery dates, and track goods receipts.</p>
        </div>
        <div className="actions">
          {!data.scoped && data.suppliers.length > 0 && (
            <select aria-label="Select supplier view" value={String(data.supplier.id)}
              onChange={(e) => setSelectedSupplierId(e.target.value)}>
              {data.suppliers.map((s) => (
                <option key={s.id} value={s.id}>{s.name}</option>
              ))}
            </select>
          )}
          <button className="button" type="button" onClick={reload}><RefreshCw size={16} aria-hidden="true" /> Refresh</button>
        </div>
      </div>

      <div className="inline-banner">
        <div>
          <strong><Building2 size={15} aria-hidden="true" style={{ display: 'inline', marginRight: 6 }} />{data.supplier.companyName}</strong>
          <div className="muted">{data.supplier.contactPerson} · {data.supplier.email} · {data.supplier.phone}</div>
        </div>
        <span className={`status status-${data.supplier.status.toLowerCase()}`}>{data.supplier.status}</span>
      </div>

      {message && <p role="status" className="feedback success">{message}</p>}
      {actionError && <Feedback error={actionError} />}

      <div className="metrics">
        <div className="metric"><div className="metric-label">Open Purchase Orders</div><div className="metric-value">{data.stats.openOrders}</div></div>
        <div className="metric"><div className="metric-label">Completed Orders</div><div className="metric-value">{data.stats.completedOrders}</div></div>
        <div className="metric"><div className="metric-label">Recorded GRNs</div><div className="metric-value">{data.stats.totalGrns}</div></div>
        <div className="metric"><div className="metric-label">Total Order Value</div><div className="metric-value">{formatMoney(data.stats.totalOrderValue)}</div></div>
      </div>

      <div className="panel">
        <div className="panel-header"><h2>Purchase Orders</h2></div>
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>PO</th>
                <th>Warehouse</th>
                <th>Expected</th>
                <th>Promised Date</th>
                <th className="numeric">Amount</th>
                <th>Status</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              {data.purchaseOrders.map((po) => (
                <tr key={po.id}>
                  <td><strong>{po.poNumber}</strong><small>{po.items.length} item(s)</small></td>
                  <td>{po.warehouseName ?? '—'}</td>
                  <td>{formatDate(po.expectedDeliveryDate)}</td>
                  <td>{po.supplierPromisedDate ? formatDate(po.supplierPromisedDate) : 'Pending ack'}</td>
                  <td className="numeric">{formatMoney(po.totalAmount)}</td>
                  <td><span className={`status status-${po.status.toLowerCase()}`}>{po.status.replaceAll('_', ' ')}</span></td>
                  <td>
                    <div className="actions">
                      {['SUBMITTED', 'APPROVED', 'PARTIALLY_RECEIVED'].includes(po.status) && (
                        <button className="button" type="button" onClick={() => {
                          setAckPo(po);
                          setPromisedDate(po.supplierPromisedDate ?? po.expectedDeliveryDate ?? new Date().toISOString().slice(0, 10));
                          setAckNote(po.supplierNotes ?? '');
                        }} title="Acknowledge & set promised date">
                          <CheckCircle size={15} aria-hidden="true" /> Acknowledge
                        </button>
                      )}
                      <button className="button" type="button" onClick={() => { setMsgPo(po); setMsgText(''); }} title="Send dispatch note">
                        <MessageSquare size={15} aria-hidden="true" /> Note
                      </button>
                      <button className="button" type="button" onClick={() => exportPoPdf(po)} title="Download PDF">
                        <Download size={15} aria-hidden="true" /> PDF
                      </button>
                    </div>
                  </td>
                </tr>
              ))}
              {data.purchaseOrders.length === 0 && <tr><td colSpan={7}>No active purchase orders for this supplier.</td></tr>}
            </tbody>
          </table>
        </div>
      </div>

      <div className="grid-two" style={{ marginTop: 18 }}>
        <section className="panel">
          <div className="panel-header"><h2>Goods Receipts History</h2></div>
          <div className="table-wrap">
            <table>
              <thead><tr><th>GRN</th><th>PO</th><th>Received</th><th className="numeric">Accepted Value</th><th>Status</th></tr></thead>
              <tbody>
                {data.grns.map((g) => (
                  <tr key={g.id}>
                    <td><strong>{g.grnNumber}</strong><small>{g.warehouseName}</small></td>
                    <td>{g.poNumber}</td>
                    <td>{formatDate(g.receivedDate)}</td>
                    <td className="numeric">{formatMoney(g.totalAcceptedValue)}</td>
                    <td><span className={`status status-${g.status.toLowerCase()}`}>{g.status}</span></td>
                  </tr>
                ))}
                {data.grns.length === 0 && <tr><td colSpan={5}>No GRNs recorded yet.</td></tr>}
              </tbody>
            </table>
          </div>
        </section>

        <section className="panel">
          <div className="panel-header"><h2>Portal Activity &amp; Messages</h2></div>
          <div className="table-wrap">
            <table>
              <thead><tr><th>Action</th><th>Message</th><th>Actor</th></tr></thead>
              <tbody>
                {data.interactions.map((i) => (
                  <tr key={i.id}>
                    <td><strong>{i.action.replaceAll('_', ' ')}</strong><small>{formatDate(i.createdAt)}</small></td>
                    <td>{i.message}</td>
                    <td>{i.actor}</td>
                  </tr>
                ))}
                {data.interactions.length === 0 && <tr><td colSpan={3}>No portal communications yet.</td></tr>}
              </tbody>
            </table>
          </div>
        </section>
      </div>

      {ackPo && (
        <div className="modal-backdrop">
          <section className="panel modal-dialog" role="dialog" aria-modal="true" aria-labelledby="ack-po-title">
            <div className="modal-heading">
              <h2 id="ack-po-title">Acknowledge {ackPo.poNumber}</h2>
              <button className="button" type="button" onClick={() => setAckPo(null)} aria-label="Close"><X size={17} aria-hidden="true" /></button>
            </div>
            <form onSubmit={submitAck}>
              <label className="field">
                <span>Promised Delivery Date</span>
                <input required type="date" value={promisedDate} onChange={(e) => setPromisedDate(e.target.value)} />
              </label>
              <label className="field">
                <span>Delivery / Dispatch Note</span>
                <textarea maxLength={500} value={ackNote} onChange={(e) => setAckNote(e.target.value)}
                  placeholder="Carrier details, batch info, or lead-time update" />
              </label>
              <div className="actions end">
                <button className="button" type="button" onClick={() => setAckPo(null)}>Cancel</button>
                <button className="button primary" disabled={saving}>{saving ? 'Saving…' : 'Confirm Acknowledgement'}</button>
              </div>
            </form>
          </section>
        </div>
      )}

      {msgPo && (
        <div className="modal-backdrop">
          <section className="panel modal-dialog" role="dialog" aria-modal="true" aria-labelledby="msg-po-title">
            <div className="modal-heading">
              <h2 id="msg-po-title">Send Note for {msgPo.poNumber}</h2>
              <button className="button" type="button" onClick={() => setMsgPo(null)} aria-label="Close"><X size={17} aria-hidden="true" /></button>
            </div>
            <form onSubmit={submitNote}>
              <label className="field">
                <span>Message / Tracking Update</span>
                <textarea required maxLength={500} value={msgText} onChange={(e) => setMsgText(e.target.value)}
                  placeholder="Share tracking number, packing list note, or ETA update" />
              </label>
              <div className="actions end">
                <button className="button" type="button" onClick={() => setMsgPo(null)}>Cancel</button>
                <button className="button primary" disabled={saving}>{saving ? 'Sending…' : 'Send Note'}</button>
              </div>
            </form>
          </section>
        </div>
      )}
    </section>
  );
}
