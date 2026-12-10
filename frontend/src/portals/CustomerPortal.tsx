import { useContext, useState, type FormEvent } from 'react';
import { CheckCircle, Download, MessageSquare, RefreshCw, UserCheck, X, XCircle } from 'lucide-react';
import { AccessContext, queryPath, request, useResource } from '../warehouse/api';
import { Feedback, Loading } from '../warehouse/ui';
import { downloadExport, formatDate, formatMoney } from '../shared/exportDownload';

type PartnerOption = { id: number; code: string; name: string };
type PortalInteraction = { id: number; entityType: string; entityId: number; action: string; message: string; actor: string; createdAt: string };
type CustomerQuote = {
  id: number;
  quoteNumber: string;
  status: string;
  validUntil: string;
  totalAmount: number;
  notes: string | null;
  createdAt: string;
  items: { id: number; sku: string; productName: string; quantity: number; unitPrice: number; lineTotal: number }[];
};
type CustomerOrder = {
  id: number;
  orderNumber: string;
  status: string;
  warehouseName: string;
  orderDate: string;
  expectedDeliveryDate: string | null;
  totalAmount: number;
  shippingAddress: string | null;
  notes: string | null;
  items: { id: number; sku: string; productName: string; quantity: number; fulfilledQuantity: number; lineTotal: number }[];
};
type CustomerDashboard = {
  scoped: boolean;
  customers: PartnerOption[];
  customer: {
    id: number; code: string; companyName: string; contactPerson: string; email: string; phone: string;
    address: string; city: string; taxId: string | null; creditLimit: number; status: string;
  };
  stats: { openQuotations: number; activeOrders: number; deliveredOrders: number; totalSpend: number };
  quotations: CustomerQuote[];
  salesOrders: CustomerOrder[];
  interactions: PortalInteraction[];
};

const API = '/api/portal/customer';

export default function CustomerPortal({ scopedCustomerId }: { scopedCustomerId: number | null }) {
  const token = useContext(AccessContext);
  const [selectedCustomerId, setSelectedCustomerId] = useState<string>(scopedCustomerId ? String(scopedCustomerId) : '');
  const [respondingQuote, setRespondingQuote] = useState<{ quote: CustomerQuote; accept: boolean } | null>(null);
  const [responseNote, setResponseNote] = useState('');
  const [inquiryOrder, setInquiryOrder] = useState<CustomerOrder | null>(null);
  const [inquiryText, setInquiryText] = useState('');
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState('');
  const [actionError, setActionError] = useState<Error>();

  const dashPath = queryPath(`${API}/dashboard`, { customerId: selectedCustomerId || undefined });
  const { value: data, error, reload } = useResource<CustomerDashboard>(dashPath);

  async function submitQuoteResponse(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!respondingQuote) return;
    setSaving(true);
    setActionError(undefined);
    setMessage('');
    try {
      const path = queryPath(`${API}/quotations/${respondingQuote.quote.id}/respond`, {
        customerId: data?.scoped ? undefined : data?.customer.id,
      });
      await request(path, token, {
        method: 'POST',
        body: JSON.stringify({ accept: respondingQuote.accept, note: responseNote.trim() || null }),
      });
      setMessage(`Quotation ${respondingQuote.quote.quoteNumber} ${respondingQuote.accept ? 'accepted' : 'rejected'}.`);
      setRespondingQuote(null);
      setResponseNote('');
      reload();
    } catch (failure) {
      setActionError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  async function submitInquiry(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!inquiryOrder) return;
    setSaving(true);
    setActionError(undefined);
    setMessage('');
    try {
      const path = queryPath(`${API}/sales-orders/${inquiryOrder.id}/inquiry`, {
        customerId: data?.scoped ? undefined : data?.customer.id,
      });
      await request(path, token, {
        method: 'POST',
        body: JSON.stringify({ message: inquiryText }),
      });
      setMessage(`Inquiry submitted for ${inquiryOrder.orderNumber}.`);
      setInquiryOrder(null);
      setInquiryText('');
      reload();
    } catch (failure) {
      setActionError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  async function exportPdf(kind: 'quotations' | 'sales-orders', id: number, filename: string) {
    setActionError(undefined);
    try {
      const path = queryPath(`${API}/${kind}/${id}/export/pdf`, {
        customerId: data?.scoped ? undefined : data?.customer.id,
      });
      await downloadExport(path, token, filename);
    } catch (failure) {
      setActionError(failure as Error);
    }
  }

  if (error) return <Feedback error={error} retry={reload} />;
  if (!data) return <Loading>Loading Customer Portal…</Loading>;

  return (
    <section>
      <div className="page-heading">
        <div>
          <p className="eyebrow">EXTERNAL PARTNER PORTAL</p>
          <h1>Customer Portal</h1>
          <p>Review commercial quotations, approve proposals, track order fulfillment, and raise inquiries.</p>
        </div>
        <div className="actions">
          {!data.scoped && data.customers.length > 0 && (
            <select aria-label="Select customer view" value={String(data.customer.id)}
              onChange={(e) => setSelectedCustomerId(e.target.value)}>
              {data.customers.map((c) => (
                <option key={c.id} value={c.id}>{c.code} · {c.name}</option>
              ))}
            </select>
          )}
          <button className="button" type="button" onClick={reload}><RefreshCw size={16} aria-hidden="true" /> Refresh</button>
        </div>
      </div>

      <div className="inline-banner">
        <div>
          <strong><UserCheck size={15} aria-hidden="true" style={{ display: 'inline', marginRight: 6 }} />{data.customer.companyName} ({data.customer.code})</strong>
          <div className="muted">{data.customer.contactPerson} · {data.customer.email} · Credit Limit {formatMoney(data.customer.creditLimit)}</div>
        </div>
        <span className={`status status-${data.customer.status.toLowerCase()}`}>{data.customer.status}</span>
      </div>

      {message && <p role="status" className="feedback success">{message}</p>}
      {actionError && <Feedback error={actionError} />}

      <div className="metrics">
        <div className="metric"><div className="metric-label">Open Quotations</div><div className="metric-value">{data.stats.openQuotations}</div></div>
        <div className="metric"><div className="metric-label">Active Orders</div><div className="metric-value">{data.stats.activeOrders}</div></div>
        <div className="metric"><div className="metric-label">Delivered Orders</div><div className="metric-value">{data.stats.deliveredOrders}</div></div>
        <div className="metric"><div className="metric-label">Total Order Spend</div><div className="metric-value">{formatMoney(data.stats.totalSpend)}</div></div>
      </div>

      <div className="panel">
        <div className="panel-header"><h2>Quotations</h2></div>
        <div className="table-wrap">
          <table>
            <thead><tr><th>Quote</th><th>Items</th><th>Valid Until</th><th className="numeric">Total</th><th>Status</th><th>Actions</th></tr></thead>
            <tbody>
              {data.quotations.map((q) => (
                <tr key={q.id}>
                  <td><strong>{q.quoteNumber}</strong></td>
                  <td>{q.items.length} line(s)</td>
                  <td>{formatDate(q.validUntil)}</td>
                  <td className="numeric">{formatMoney(q.totalAmount)}</td>
                  <td><span className={`status status-${q.status.toLowerCase()}`}>{q.status}</span></td>
                  <td>
                    <div className="actions">
                      {q.status === 'SENT' && (
                        <>
                          <button className="button" type="button" onClick={() => { setRespondingQuote({ quote: q, accept: true }); setResponseNote(''); }}>
                            <CheckCircle size={15} aria-hidden="true" /> Accept
                          </button>
                          <button className="button" type="button" onClick={() => { setRespondingQuote({ quote: q, accept: false }); setResponseNote(''); }}>
                            <XCircle size={15} aria-hidden="true" /> Reject
                          </button>
                        </>
                      )}
                      <button className="button" type="button" onClick={() => exportPdf('quotations', q.id, `${q.quoteNumber}.pdf`)}>
                        <Download size={15} aria-hidden="true" /> PDF
                      </button>
                    </div>
                  </td>
                </tr>
              ))}
              {data.quotations.length === 0 && <tr><td colSpan={6}>No quotations shared with this customer.</td></tr>}
            </tbody>
          </table>
        </div>
      </div>

      <div className="panel">
        <div className="panel-header"><h2>Sales Orders &amp; Delivery Status</h2></div>
        <div className="table-wrap">
          <table>
            <thead><tr><th>Order</th><th>Warehouse</th><th>Order Date</th><th>Expected Delivery</th><th className="numeric">Total</th><th>Status</th><th>Actions</th></tr></thead>
            <tbody>
              {data.salesOrders.map((o) => (
                <tr key={o.id}>
                  <td><strong>{o.orderNumber}</strong><small>{o.items.length} item(s)</small></td>
                  <td>{o.warehouseName}</td>
                  <td>{formatDate(o.orderDate)}</td>
                  <td>{formatDate(o.expectedDeliveryDate)}</td>
                  <td className="numeric">{formatMoney(o.totalAmount)}</td>
                  <td><span className={`status status-${o.status.toLowerCase()}`}>{o.status.replaceAll('_', ' ')}</span></td>
                  <td>
                    <div className="actions">
                      <button className="button" type="button" onClick={() => { setInquiryOrder(o); setInquiryText(''); }}>
                        <MessageSquare size={15} aria-hidden="true" /> Inquiry
                      </button>
                      <button className="button" type="button" onClick={() => exportPdf('sales-orders', o.id, `${o.orderNumber}.pdf`)}>
                        <Download size={15} aria-hidden="true" /> PDF
                      </button>
                    </div>
                  </td>
                </tr>
              ))}
              {data.salesOrders.length === 0 && <tr><td colSpan={7}>No orders placed yet.</td></tr>}
            </tbody>
          </table>
        </div>
      </div>

      <div className="panel">
        <div className="panel-header"><h2>Recent Portal Activity</h2></div>
        <div className="table-wrap">
          <table>
            <thead><tr><th>Action</th><th>Details</th><th>Actor</th></tr></thead>
            <tbody>
              {data.interactions.map((i) => (
                <tr key={i.id}>
                  <td><strong>{i.action.replaceAll('_', ' ')}</strong><small>{formatDate(i.createdAt)}</small></td>
                  <td>{i.message}</td>
                  <td>{i.actor}</td>
                </tr>
              ))}
              {data.interactions.length === 0 && <tr><td colSpan={3}>No portal activity recorded yet.</td></tr>}
            </tbody>
          </table>
        </div>
      </div>

      {respondingQuote && (
        <div className="modal-backdrop">
          <section className="panel modal-dialog" role="dialog" aria-modal="true" aria-labelledby="quote-resp-title">
            <div className="modal-heading">
              <h2 id="quote-resp-title">{respondingQuote.accept ? 'Accept' : 'Reject'} {respondingQuote.quote.quoteNumber}</h2>
              <button className="button" type="button" onClick={() => setRespondingQuote(null)} aria-label="Close"><X size={17} aria-hidden="true" /></button>
            </div>
            <form onSubmit={submitQuoteResponse}>
              <label className="field">
                <span>Comment / PO Reference (optional)</span>
                <textarea maxLength={500} value={responseNote} onChange={(e) => setResponseNote(e.target.value)}
                  placeholder="Include PO number or reason" />
              </label>
              <div className="actions end">
                <button className="button" type="button" onClick={() => setRespondingQuote(null)}>Cancel</button>
                <button className="button primary" disabled={saving}>{saving ? 'Submitting…' : respondingQuote.accept ? 'Accept Quotation' : 'Reject Quotation'}</button>
              </div>
            </form>
          </section>
        </div>
      )}

      {inquiryOrder && (
        <div className="modal-backdrop">
          <section className="panel modal-dialog" role="dialog" aria-modal="true" aria-labelledby="order-inq-title">
            <div className="modal-heading">
              <h2 id="order-inq-title">Order Inquiry · {inquiryOrder.orderNumber}</h2>
              <button className="button" type="button" onClick={() => setInquiryOrder(null)} aria-label="Close"><X size={17} aria-hidden="true" /></button>
            </div>
            <form onSubmit={submitInquiry}>
              <label className="field">
                <span>Message to Fulfillment Team</span>
                <textarea required maxLength={500} value={inquiryText} onChange={(e) => setInquiryText(e.target.value)}
                  placeholder="Ask about delivery schedule, carrier tracking, or invoice" />
              </label>
              <div className="actions end">
                <button className="button" type="button" onClick={() => setInquiryOrder(null)}>Cancel</button>
                <button className="button primary" disabled={saving}>{saving ? 'Sending…' : 'Send Inquiry'}</button>
              </div>
            </form>
          </section>
        </div>
      )}
    </section>
  );
}
