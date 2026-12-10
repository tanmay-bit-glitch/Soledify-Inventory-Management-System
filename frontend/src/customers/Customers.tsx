import { useContext, useState, type FormEvent } from 'react';
import { Plus, Search, Pencil, Ban, X, Users, RefreshCw, CheckCircle, Download, Eye } from 'lucide-react';
import { AccessContext, queryPath, request, useResource } from '../warehouse/api';
import { Feedback, Loading } from '../warehouse/ui';
import { downloadExport, formatMoney } from '../shared/exportDownload';

type Customer = {
  id: number;
  code: string;
  companyName: string;
  contactPerson: string;
  email: string;
  phone: string;
  address: string;
  city: string;
  region: string;
  postalCode: string;
  country: string;
  taxId: string | null;
  creditLimit: number;
  status: 'ACTIVE' | 'INACTIVE';
  quotationCount: number;
  salesOrderCount: number;
  totalSalesValue: number;
  createdAt: string;
  updatedAt: string;
};

type CustomerInput = {
  code: string;
  companyName: string;
  contactPerson: string;
  email: string;
  phone: string;
  address: string;
  city: string;
  region: string;
  postalCode: string;
  country: string;
  taxId: string;
  creditLimit: string;
};

const API = '/api/customers';

const emptyForm: CustomerInput = {
  code: '',
  companyName: '',
  contactPerson: '',
  email: '',
  phone: '',
  address: '',
  city: '',
  region: '',
  postalCode: '',
  country: 'India',
  taxId: '',
  creditLimit: '0',
};

export default function Customers({ canManage }: { canManage: boolean }) {
  const token = useContext(AccessContext);
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState('');

  const { value, error, reload } = useResource<Customer[]>(
    queryPath(API, { search, status: statusFilter }),
  );

  const [editing, setEditing] = useState<Customer | null>(null);
  const [viewing, setViewing] = useState<Customer | null>(null);
  const [showForm, setShowForm] = useState(false);
  const [form, setForm] = useState<CustomerInput>(emptyForm);
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState('');
  const [actionError, setActionError] = useState<Error>();

  const closeForm = () => {
    setShowForm(false);
    setEditing(null);
    setForm(emptyForm);
    setActionError(undefined);
  };

  const openCreate = () => {
    setEditing(null);
    setForm(emptyForm);
    setActionError(undefined);
    setMessage('');
    setShowForm(true);
  };

  const openEdit = (customer: Customer) => {
    setEditing(customer);
    setForm({
      code: customer.code,
      companyName: customer.companyName,
      contactPerson: customer.contactPerson,
      email: customer.email,
      phone: customer.phone,
      address: customer.address,
      city: customer.city ?? '',
      region: customer.region ?? '',
      postalCode: customer.postalCode ?? '',
      country: customer.country || 'India',
      taxId: customer.taxId ?? '',
      creditLimit: String(customer.creditLimit ?? 0),
    });
    setActionError(undefined);
    setMessage('');
    setShowForm(true);
  };

  async function saveCustomer(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setSaving(true);
    setActionError(undefined);
    setMessage('');
    try {
      const payload = {
        ...form,
        code: form.code.trim() || null,
        taxId: form.taxId.trim() || null,
        creditLimit: Number(form.creditLimit) || 0,
      };
      const url = editing ? `${API}/${editing.id}` : API;
      const method = editing ? 'PUT' : 'POST';
      await request<Customer>(url, token, { method, body: JSON.stringify(payload) });
      closeForm();
      setMessage(editing ? 'Customer updated successfully.' : 'Customer added successfully.');
      reload();
    } catch (failure) {
      setActionError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  async function toggleStatus(customer: Customer) {
    const action = customer.status === 'ACTIVE' ? 'deactivate' : 'reactivate';
    if (!window.confirm(`${action === 'deactivate' ? 'Deactivate' : 'Reactivate'} ${customer.companyName}?`)) return;
    setActionError(undefined);
    setMessage('');
    try {
      await request<Customer>(`${API}/${customer.id}/${action}`, token, { method: 'POST' });
      setMessage(`Customer ${action === 'deactivate' ? 'deactivated' : 'reactivated'} successfully.`);
      reload();
    } catch (failure) {
      setActionError(failure as Error);
    }
  }

  async function exportFile(kind: 'pdf' | 'excel') {
    setActionError(undefined);
    try {
      const path = queryPath(`${API}/export/${kind}`, { search, status: statusFilter });
      await downloadExport(path, token, `customers.${kind === 'pdf' ? 'pdf' : 'xlsx'}`);
    } catch (failure) {
      setActionError(failure as Error);
    }
  }

  if (error) return <Feedback error={error} retry={reload} />;
  if (!value) return <Loading>Loading customers…</Loading>;

  return (
    <section>
      <div className="page-heading">
        <div>
          <p className="eyebrow">COMMERCIAL</p>
          <h1>Customers</h1>
          <p>Manage customer accounts, credit limits, and commercial activity.</p>
        </div>
        <div className="actions">
          <button className="button" type="button" onClick={() => exportFile('pdf')}>
            <Download size={16} aria-hidden="true" /> Export PDF
          </button>
          <button className="button" type="button" onClick={() => exportFile('excel')}>
            <Download size={16} aria-hidden="true" /> Export Excel
          </button>
          {canManage && (
            <button className="button primary" type="button" onClick={openCreate}>
              <Plus size={17} aria-hidden="true" /> Add customer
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
              <Search size={17} aria-hidden="true" />
              <input
                value={search}
                onChange={(e) => setSearch(e.target.value)}
                placeholder="Search customers…"
                aria-label="Search customers"
              />
            </label>
            <select aria-label="Customer status" value={statusFilter} onChange={(e) => setStatusFilter(e.target.value)}>
              <option value="">All statuses</option>
              <option value="ACTIVE">Active</option>
              <option value="INACTIVE">Inactive</option>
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
                <th>Code</th>
                <th>Company</th>
                <th>Contact</th>
                <th>City</th>
                <th>Quotes / Orders</th>
                <th className="numeric">Sales Value</th>
                <th>Status</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              {value.map((customer) => (
                <tr key={customer.id}>
                  <td><strong>{customer.code}</strong></td>
                  <td>
                    <strong>{customer.companyName}</strong>
                    <small>{customer.email}</small>
                  </td>
                  <td>
                    {customer.contactPerson}
                    <small>{customer.phone}</small>
                  </td>
                  <td>{customer.city || '—'}</td>
                  <td>{customer.quotationCount} / {customer.salesOrderCount}</td>
                  <td className="numeric">{formatMoney(customer.totalSalesValue)}</td>
                  <td>
                    <span className={`status status-${customer.status.toLowerCase()}`}>{customer.status}</span>
                  </td>
                  <td>
                    <div className="actions">
                      <button className="button" type="button" onClick={() => setViewing(customer)} title="View details"
                        aria-label={`View ${customer.companyName}`}>
                        <Eye size={15} aria-hidden="true" />
                      </button>
                      {canManage && (
                        <>
                          <button className="button" type="button" onClick={() => openEdit(customer)} title="Edit customer"
                            aria-label={`Edit ${customer.companyName}`}>
                            <Pencil size={15} aria-hidden="true" />
                          </button>
                          <button className="button" type="button" onClick={() => toggleStatus(customer)}
                            title={customer.status === 'ACTIVE' ? 'Deactivate' : 'Reactivate'}
                            aria-label={`${customer.status === 'ACTIVE' ? 'Deactivate' : 'Reactivate'} ${customer.companyName}`}>
                            {customer.status === 'ACTIVE' ? <Ban size={15} aria-hidden="true" /> : <CheckCircle size={15} aria-hidden="true" />}
                          </button>
                        </>
                      )}
                    </div>
                  </td>
                </tr>
              ))}
              {value.length === 0 && (
                <tr><td colSpan={8}>No customers found.</td></tr>
              )}
            </tbody>
          </table>
        </div>
        <p className="muted"><Users size={15} aria-hidden="true" /> {value.length} customer(s)</p>
      </div>

      {viewing && (
        <div className="modal-backdrop">
          <section className="panel modal-dialog" role="dialog" aria-modal="true" aria-labelledby="customer-view-title">
            <div className="modal-heading">
              <div>
                <p className="eyebrow">{viewing.code}</p>
                <h2 id="customer-view-title">{viewing.companyName}</h2>
              </div>
              <button className="button" type="button" onClick={() => setViewing(null)} aria-label="Close">
                <X size={17} aria-hidden="true" />
              </button>
            </div>
            <dl className="site-fields">
              <div><dt>Contact</dt><dd>{viewing.contactPerson}</dd></div>
              <div><dt>Email</dt><dd>{viewing.email}</dd></div>
              <div><dt>Phone</dt><dd>{viewing.phone}</dd></div>
              <div><dt>Tax ID / GSTIN</dt><dd>{viewing.taxId || '—'}</dd></div>
              <div><dt>Credit Limit</dt><dd>{formatMoney(viewing.creditLimit)}</dd></div>
              <div><dt>Cumulative Sales</dt><dd>{formatMoney(viewing.totalSalesValue)}</dd></div>
              <div><dt>Address</dt><dd>{[viewing.address, viewing.city, viewing.region, viewing.postalCode, viewing.country].filter(Boolean).join(', ')}</dd></div>
            </dl>
          </section>
        </div>
      )}

      {showForm && canManage && (
        <div className="modal-backdrop">
          <section className="panel modal-dialog" role="dialog" aria-modal="true" aria-labelledby="customer-form-title">
            <div className="modal-heading">
              <h2 id="customer-form-title">{editing ? `Edit ${editing.code}` : 'Add customer'}</h2>
              <button className="button" type="button" onClick={closeForm} aria-label="Close"><X size={17} aria-hidden="true" /></button>
            </div>
            <form onSubmit={saveCustomer}>
              <div className="form-grid">
                <label className="field">
                  <span>Customer code (optional)</span>
                  <input maxLength={32} value={form.code} placeholder="Auto-generated if blank"
                    onChange={(e) => setForm({ ...form, code: e.target.value })} />
                </label>
                <label className="field">
                  <span>Company name</span>
                  <input required maxLength={160} value={form.companyName}
                    onChange={(e) => setForm({ ...form, companyName: e.target.value })} />
                </label>
                <label className="field">
                  <span>Contact person</span>
                  <input required maxLength={120} value={form.contactPerson}
                    onChange={(e) => setForm({ ...form, contactPerson: e.target.value })} />
                </label>
                <label className="field">
                  <span>Email</span>
                  <input required type="email" maxLength={160} value={form.email}
                    onChange={(e) => setForm({ ...form, email: e.target.value })} />
                </label>
                <label className="field">
                  <span>Phone</span>
                  <input required type="tel" pattern={'[0-9\\+\\(\\) .\\-]{7,32}'} value={form.phone}
                    onChange={(e) => setForm({ ...form, phone: e.target.value })} />
                </label>
                <label className="field">
                  <span>Tax ID / GSTIN</span>
                  <input maxLength={40} value={form.taxId}
                    onChange={(e) => setForm({ ...form, taxId: e.target.value })} />
                </label>
                <label className="field full">
                  <span>Street address</span>
                  <input required maxLength={240} value={form.address}
                    onChange={(e) => setForm({ ...form, address: e.target.value })} />
                </label>
                <label className="field">
                  <span>City</span>
                  <input maxLength={80} value={form.city} onChange={(e) => setForm({ ...form, city: e.target.value })} />
                </label>
                <label className="field">
                  <span>State / Region</span>
                  <input maxLength={80} value={form.region} onChange={(e) => setForm({ ...form, region: e.target.value })} />
                </label>
                <label className="field">
                  <span>Postal code</span>
                  <input maxLength={20} value={form.postalCode} onChange={(e) => setForm({ ...form, postalCode: e.target.value })} />
                </label>
                <label className="field">
                  <span>Credit limit (INR)</span>
                  <input type="number" min="0" step="0.01" value={form.creditLimit}
                    onChange={(e) => setForm({ ...form, creditLimit: e.target.value })} />
                </label>
              </div>
              {actionError && <Feedback error={actionError} />}
              <div className="actions end">
                <button className="button" type="button" onClick={closeForm}>Cancel</button>
                <button className="button primary" disabled={saving}>
                  {saving ? 'Saving…' : editing ? 'Update customer' : 'Save customer'}
                </button>
              </div>
            </form>
          </section>
        </div>
      )}
    </section>
  );
}
