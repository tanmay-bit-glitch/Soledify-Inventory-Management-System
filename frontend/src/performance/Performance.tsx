import { ScoreChart } from '../shared/Charts';
import { useContext, useState, type FormEvent } from 'react';
import { Award, Download, Pencil, Plus, RefreshCw, Users, X } from 'lucide-react';
import { AccessContext, request, useResource } from '../warehouse/api';
import { Feedback, Loading } from '../warehouse/ui';
import { downloadExport, formatMoney } from '../shared/exportDownload';

type SupplierPerf = {
  supplierId: number;
  companyName: string;
  contactPerson: string;
  status: string;
  totalOrders: number;
  completedOrders: number;
  cancelledOrders: number;
  totalSpend: number;
  grnCount: number;
  onTimeDeliveryRate: number;
  averageLeadDays: number;
  qualityAcceptanceRate: number;
  overallScore: number;
  ratingTier: string;
};

type EmployeePerf = {
  employeeId: number;
  subject: string;
  fullName: string;
  email: string;
  department: string;
  roleTitle: string;
  salesTarget: number;
  active: boolean;
  salesOrderCount: number;
  salesRevenue: number;
  targetAttainmentPercent: number;
  quotationCount: number;
  convertedQuotationCount: number;
  quoteConversionPercent: number;
  purchaseOrdersCreated: number;
  purchaseOrdersApproved: number;
  grnsProcessed: number;
  totalScore: number;
};

type EmployeeInput = {
  subject: string;
  fullName: string;
  email: string;
  department: string;
  roleTitle: string;
  salesTarget: string;
};

const API = '/api/performance';
const emptyEmployee: EmployeeInput = {
  subject: '',
  fullName: '',
  email: '',
  department: 'Sales',
  roleTitle: 'Sales Executive',
  salesTarget: '500000',
};

export default function Performance({ canManage }: { canManage: boolean }) {
  const token = useContext(AccessContext);
  const [tab, setTab] = useState<'suppliers' | 'employees'>('suppliers');

  const suppliersRes = useResource<SupplierPerf[]>(`${API}/suppliers`);
  const employeesRes = useResource<EmployeePerf[]>(`${API}/employees`);

  const [showEmpForm, setShowEmpForm] = useState(false);
  const [editingEmp, setEditingEmp] = useState<EmployeePerf | null>(null);
  const [empForm, setEmpForm] = useState<EmployeeInput>(emptyEmployee);
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState('');
  const [actionError, setActionError] = useState<Error>();

  function openAddEmployee() {
    setEditingEmp(null);
    setEmpForm(emptyEmployee);
    setActionError(undefined);
    setShowEmpForm(true);
  }

  function openEditEmployee(emp: EmployeePerf) {
    setEditingEmp(emp);
    setEmpForm({
      subject: emp.subject,
      fullName: emp.fullName,
      email: emp.email,
      department: emp.department,
      roleTitle: emp.roleTitle,
      salesTarget: String(emp.salesTarget),
    });
    setActionError(undefined);
    setShowEmpForm(true);
  }

  async function saveEmployee(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setSaving(true);
    setActionError(undefined);
    setMessage('');
    try {
      const payload = { ...empForm, salesTarget: Number(empForm.salesTarget) || 0, active: true };
      const url = editingEmp ? `${API}/employees/${editingEmp.employeeId}` : `${API}/employees`;
      const method = editingEmp ? 'PUT' : 'POST';
      await request<EmployeePerf>(url, token, { method, body: JSON.stringify(payload) });
      setShowEmpForm(false);
      setMessage(editingEmp ? 'Employee profile updated.' : 'Employee added to scorecard.');
      employeesRes.reload();
    } catch (failure) {
      setActionError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  async function exportFile(kind: 'pdf' | 'excel') {
    setActionError(undefined);
    try {
      await downloadExport(`${API}/${tab}/export/${kind}`, token, `${tab}-performance.${kind === 'pdf' ? 'pdf' : 'xlsx'}`);
    } catch (failure) {
      setActionError(failure as Error);
    }
  }

  const suppliers = suppliersRes.value ?? [];
  const employees = employeesRes.value ?? [];
  const totalSpend = suppliers.reduce((s, r) => s + r.totalSpend, 0);
  const ratedSuppliers = suppliers.filter((s) => s.ratingTier !== 'NO_DATA');
  const avgScore = ratedSuppliers.length
    ? (ratedSuppliers.reduce((s, r) => s + r.overallScore, 0) / ratedSuppliers.length).toFixed(1)
    : '0.0';
  const totalEmpSales = employees.reduce((s, r) => s + r.salesRevenue, 0);

  return (
    <section>
      <div className="page-heading">
        <div>
          <p className="eyebrow">PERFORMANCE SCORECARDS</p>
          <h1>Supplier &amp; Employee Performance</h1>
          <p>Evaluate vendor delivery reliability and quality alongside team sales &amp; procurement output.</p>
        </div>
        <div className="actions">
          <button className="button" type="button" onClick={() => exportFile('pdf')}>
            <Download size={16} aria-hidden="true" /> Export PDF
          </button>
          <button className="button" type="button" onClick={() => exportFile('excel')}>
            <Download size={16} aria-hidden="true" /> Export Excel
          </button>
          {canManage && tab === 'employees' && (
            <button className="button primary" type="button" onClick={openAddEmployee}>
              <Plus size={16} aria-hidden="true" /> Add Employee
            </button>
          )}
        </div>
      </div>

      {message && <p role="status" className="feedback success">{message}</p>}
      {actionError && <Feedback error={actionError} />}

      <div className="metrics">
        <div className="metric">
          <div className="metric-label"><Award size={16} aria-hidden="true" /> Avg Supplier Score</div>
          <div className="metric-value">{avgScore} / 100</div>
        </div>
        <div className="metric">
          <div className="metric-label">Procurement Spend</div>
          <div className="metric-value">{formatMoney(totalSpend)}</div>
        </div>
        <div className="metric">
          <div className="metric-label"><Users size={16} aria-hidden="true" /> Tracked Employees</div>
          <div className="metric-value">{employees.length}</div>
        </div>
        <div className="metric">
          <div className="metric-label">Team Sales Revenue</div>
          <div className="metric-value">{formatMoney(totalEmpSales)}</div>
        </div>
      </div>

      <div className="tabs" role="tablist">
        <button type="button" role="tab" aria-selected={tab === 'suppliers'}
          className={tab === 'suppliers' ? 'selected' : ''} onClick={() => setTab('suppliers')}>
          Supplier Performance
        </button>
        <button type="button" role="tab" aria-selected={tab === 'employees'}
          className={tab === 'employees' ? 'selected' : ''} onClick={() => setTab('employees')}>
          Employee Performance
        </button>
      </div>

      {tab === 'suppliers' ? <ScoreChart title="Top supplier scores (out of 100)" scores={suppliers.map(s => ({
        id: s.supplierId, name: s.companyName, value: s.overallScore,
      }))} /> : <ScoreChart title="Top employee scores" scores={employees.map(e => ({
        id: e.employeeId, name: e.fullName, value: e.totalScore,
      }))} />}
      {tab === 'suppliers' && (
        <div className="panel">
          <div className="toolbar">
            <h2>Vendor Scorecards</h2>
            <button className="button" type="button" onClick={suppliersRes.reload}>
              <RefreshCw size={16} aria-hidden="true" /> Refresh
            </button>
          </div>
          {suppliersRes.error && <Feedback error={suppliersRes.error} retry={suppliersRes.reload} />}
          {suppliersRes.loading && !suppliersRes.value && <Loading />}
          {suppliersRes.value && (
            <div className="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th>Supplier</th>
                    <th className="numeric">POs (Done/Canc)</th>
                    <th className="numeric">GRNs</th>
                    <th className="numeric">On-Time %</th>
                    <th className="numeric">Avg Lead</th>
                    <th className="numeric">Quality %</th>
                    <th className="numeric">Total Spend</th>
                    <th className="numeric">Score</th>
                    <th>Rating</th>
                  </tr>
                </thead>
                <tbody>
                  {suppliers.map((s) => (
                    <tr key={s.supplierId}>
                      <td><strong>{s.companyName}</strong><small>{s.contactPerson} · {s.status}</small></td>
                      <td className="numeric">{s.totalOrders} ({s.completedOrders}/{s.cancelledOrders})</td>
                      <td className="numeric">{s.grnCount}</td>
                      <td className="numeric">{s.onTimeDeliveryRate}%</td>
                      <td className="numeric">{s.averageLeadDays} d</td>
                      <td className="numeric">{s.qualityAcceptanceRate}%</td>
                      <td className="numeric">{formatMoney(s.totalSpend)}</td>
                      <td className="numeric"><strong>{s.overallScore}</strong></td>
                      <td><span className={`status status-${s.ratingTier.toLowerCase()}`}>{s.ratingTier.replaceAll('_', ' ')}</span></td>
                    </tr>
                  ))}
                  {suppliers.length === 0 && <tr><td colSpan={9}>No supplier data available.</td></tr>}
                </tbody>
              </table>
            </div>
          )}
        </div>
      )}

      {tab === 'employees' && (
        <div className="panel">
          <div className="toolbar">
            <h2>Employee Leaderboard &amp; Targets</h2>
            <button className="button" type="button" onClick={employeesRes.reload}>
              <RefreshCw size={16} aria-hidden="true" /> Refresh
            </button>
          </div>
          {employeesRes.error && <Feedback error={employeesRes.error} retry={employeesRes.reload} />}
          {employeesRes.loading && !employeesRes.value && <Loading />}
          {employeesRes.value && (
            <div className="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th>Employee</th>
                    <th>Department</th>
                    <th className="numeric">SOs</th>
                    <th className="numeric">Sales Revenue</th>
                    <th className="numeric">Target</th>
                    <th>Attainment</th>
                    <th className="numeric">Quotes (Conv %)</th>
                    <th className="numeric">POs / GRNs</th>
                    <th className="numeric">Score</th>
                    {canManage && <th>Actions</th>}
                  </tr>
                </thead>
                <tbody>
                  {employees.map((emp) => (
                    <tr key={emp.employeeId}>
                      <td><strong>{emp.fullName}</strong><small>{emp.roleTitle} · {emp.subject}</small></td>
                      <td>{emp.department}</td>
                      <td className="numeric">{emp.salesOrderCount}</td>
                      <td className="numeric">{formatMoney(emp.salesRevenue)}</td>
                      <td className="numeric">{formatMoney(emp.salesTarget)}</td>
                      <td>
                        <div className="percent">
                          <progress value={Math.min(100, emp.targetAttainmentPercent)} max={100} />
                          <span>{emp.targetAttainmentPercent}%</span>
                        </div>
                      </td>
                      <td className="numeric">{emp.quotationCount} ({emp.quoteConversionPercent}%)</td>
                      <td className="numeric">{emp.purchaseOrdersCreated + emp.purchaseOrdersApproved} / {emp.grnsProcessed}</td>
                      <td className="numeric"><strong>{emp.totalScore}</strong></td>
                      {canManage && (
                        <td>
                          <button className="button" type="button" onClick={() => openEditEmployee(emp)}
                            aria-label={`Edit ${emp.fullName}`}>
                            <Pencil size={15} aria-hidden="true" />
                          </button>
                        </td>
                      )}
                    </tr>
                  ))}
                  {employees.length === 0 && <tr><td colSpan={canManage ? 10 : 9}>No employee records found.</td></tr>}
                </tbody>
              </table>
            </div>
          )}
        </div>
      )}

      {showEmpForm && canManage && (
        <div className="modal-backdrop">
          <section className="panel modal-dialog" role="dialog" aria-modal="true" aria-labelledby="emp-form-title">
            <div className="modal-heading">
              <h2 id="emp-form-title">{editingEmp ? `Edit ${editingEmp.fullName}` : 'Add Employee'}</h2>
              <button className="button" type="button" onClick={() => setShowEmpForm(false)} aria-label="Close">
                <X size={17} aria-hidden="true" />
              </button>
            </div>
            <form onSubmit={saveEmployee}>
              <div className="form-grid">
                <label className="field">
                  <span>Subject / User ID</span>
                  <input required maxLength={160} value={empForm.subject}
                    onChange={(e) => setEmpForm({ ...empForm, subject: e.target.value })} />
                </label>
                <label className="field">
                  <span>Full Name</span>
                  <input required maxLength={120} value={empForm.fullName}
                    onChange={(e) => setEmpForm({ ...empForm, fullName: e.target.value })} />
                </label>
                <label className="field">
                  <span>Email</span>
                  <input required type="email" maxLength={160} value={empForm.email}
                    onChange={(e) => setEmpForm({ ...empForm, email: e.target.value })} />
                </label>
                <label className="field">
                  <span>Department</span>
                  <input required maxLength={80} value={empForm.department}
                    onChange={(e) => setEmpForm({ ...empForm, department: e.target.value })} />
                </label>
                <label className="field">
                  <span>Role Title</span>
                  <input required maxLength={80} value={empForm.roleTitle}
                    onChange={(e) => setEmpForm({ ...empForm, roleTitle: e.target.value })} />
                </label>
                <label className="field">
                  <span>Sales Target (INR)</span>
                  <input required type="number" min="0" step="0.01" value={empForm.salesTarget}
                    onChange={(e) => setEmpForm({ ...empForm, salesTarget: e.target.value })} />
                </label>
              </div>
              {actionError && <Feedback error={actionError} />}
              <div className="actions end">
                <button className="button" type="button" onClick={() => setShowEmpForm(false)}>Cancel</button>
                <button className="button primary" disabled={saving}>{saving ? 'Saving…' : 'Save Employee'}</button>
              </div>
            </form>
          </section>
        </div>
      )}
    </section>
  );
}
