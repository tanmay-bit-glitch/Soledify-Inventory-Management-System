
import { useContext, useState, type FormEvent } from 'react';
import { Plus, Search, Pencil, Ban, X, Users, RefreshCw, CheckCircle } from 'lucide-react';
import { AccessContext, request, useResource } from '../warehouse/api';
import { Feedback, Loading } from '../warehouse/ui';

type Supplier = {
  id: number;
  companyName: string;
  contactPerson: string;
  email: string;
  phone: string;
  address: string;
  status: 'ACTIVE' | 'INACTIVE';
  createdAt: string;
  updatedAt: string;
};

type SupplierInput = Omit<Supplier, 'id' | 'status' | 'createdAt' | 'updatedAt'>;

const API = '/api/suppliers';

const emptyForm: SupplierInput = {
  companyName: '',
  contactPerson: '',
  email: '',
  phone: '',
  address: '',
};

export default function Suppliers() {
  const token = useContext(AccessContext);

  const { value, error, reload } = useResource<Supplier[]>(API);
  const [search, setSearch] = useState('');
  const [editing, setEditing] = useState<Supplier | null>(null);
  const [showForm, setShowForm] = useState(false);
  const [form, setForm] = useState<SupplierInput>(emptyForm);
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
    setShowForm(true);
    setMessage('');
  };

  const openEdit = (supplier: Supplier) => {
    setEditing(supplier);
    setForm({
      companyName: supplier.companyName,
      contactPerson: supplier.contactPerson,
      email: supplier.email,
      phone: supplier.phone,
      address: supplier.address,
    });
    setShowForm(true);
    setMessage('');
  };

  async function saveSupplier(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setSaving(true);
    setActionError(undefined);
    setMessage('');

    try {
      const url = editing ? `${API}/${editing.id}` : API;
      const method = editing ? 'PUT' : 'POST';

      await request<Supplier>(url, token, {
        method,
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(form),
      });

      closeForm();
      setMessage(editing ? 'Supplier updated successfully.' : 'Supplier added successfully.');
      reload();
    } catch (failure) {
      setActionError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  async function deactivateSupplier(supplier: Supplier) {
    if (!window.confirm(`Deactivate ${supplier.companyName}?`)) return;

    setActionError(undefined);
    setMessage('');

    try {
      await request<Supplier>(`${API}/${supplier.id}/deactivate`, token, {
        method: 'POST',
      });
      setMessage('Supplier deactivated successfully.');
      reload();
    } catch (failure) {
      setActionError(failure as Error);
    }
  }
    async function reactivateSupplier(supplier: Supplier) {
    if (!window.confirm(`Reactivate ${supplier.companyName}?`)) return;

    setActionError(undefined);
    setMessage('');

    try {
      await request<Supplier>(`${API}/${supplier.id}/reactivate`, token, {
        method: 'POST',
      });

      setMessage('Supplier reactivated successfully.');
      reload();
    } catch (failure) {
      setActionError(failure as Error);
    }
  }

  const suppliers = (value ?? []).filter((supplier) =>
    [
      supplier.companyName,
      supplier.contactPerson,
      supplier.email,
      supplier.phone,
    ].some((field) => field.toLowerCase().includes(search.toLowerCase())),
  );

  if (error) return <Feedback error={error} retry={reload} />;
  if (!value) return <Loading>Loading suppliers...</Loading>;

  return (
    <section>
      <div className="page-heading">
        <div>
          <p className="eyebrow">PROCUREMENT</p>
          <h1>Suppliers</h1>
          <p>Manage your supplier directory and contact details.</p>
        </div>
        <button className="button primary" onClick={openCreate}>
          <Plus size={17} /> Add supplier
        </button>
      </div>

      {message && <p role="status">{message}</p>}
      {actionError && <Feedback error={actionError} />}

      <div className="panel">
        <div className="toolbar">
          <label className="search-field">
            <Search size={17} />
            <input
              value={search}
              onChange={(event) => setSearch(event.target.value)}
              placeholder="Search suppliers..."
            />
          </label>
          <button className="button" onClick={reload} title="Refresh suppliers">
            <RefreshCw size={16} /> Refresh
          </button>
        </div>

        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Company</th>
                <th>Contact person</th>
                <th>Email</th>
                <th>Phone</th>
                <th>Status</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              {suppliers.map((supplier) => (
                <tr key={supplier.id}>
                  <td>{supplier.companyName}</td>
                  <td>{supplier.contactPerson}</td>
                  <td>{supplier.email}</td>
                  <td>{supplier.phone}</td>
                  <td>
                    <span className={`status status-${supplier.status.toLowerCase()}`}>
                      {supplier.status}
                    </span>
                  </td>
                  <td>
                    <div className="actions">
                      <button
                        className="button"
                        onClick={() => openEdit(supplier)}
                        title="Edit supplier"
                      >
                        <Pencil size={15} />
                      </button>
                      {supplier.status === 'ACTIVE' ? (
                        <button
                          className="button"
                          onClick={() => deactivateSupplier(supplier)}
                          title="Deactivate supplier"
                        >
                          <Ban size={15} />
                        </button>
                      ) : (
                        <button
                          className="button"
                          onClick={() => reactivateSupplier(supplier)}
                          title="Reactivate supplier"
                        >
                          <CheckCircle size={15} />
                        </button>
                      )}
                    </div>
                  </td>
                </tr>
              ))}
              {suppliers.length === 0 && (
                <tr>
                  <td colSpan={6}>No suppliers found.</td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
        <p className="muted">
          <Users size={15} /> {suppliers.length} supplier(s)
        </p>
      </div>

      {showForm && (
        <div className="modal-backdrop">
          <section className="panel supplier-modal" role="dialog" aria-modal="true" aria-labelledby="supplier-form-title">
            <div className="modal-heading">
              <h2 id="supplier-form-title">
                {editing ? 'Edit supplier' : 'Add supplier'}
              </h2>
              <button className="button" onClick={closeForm} type="button">
                <X size={17} />
              </button>
            </div>

            <form onSubmit={saveSupplier}>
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
                <span>Address</span>
                <textarea required maxLength={240} value={form.address}
                  onChange={(e) => setForm({ ...form, address: e.target.value })} />
              </label>

              {actionError && <Feedback error={actionError} />}

              <div className="actions">
                <button className="button" type="button" onClick={closeForm}>Cancel</button>
                <button className="button primary" disabled={saving}>
                  {saving ? 'Saving...' : editing ? 'Update supplier' : 'Save supplier'}
                </button>
              </div>
            </form>
          </section>
        </div>
      )}
    </section>
  );
}
