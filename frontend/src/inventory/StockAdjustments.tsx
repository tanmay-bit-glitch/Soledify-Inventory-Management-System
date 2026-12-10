import { useContext, useRef, useState, type FormEvent } from 'react';
import { AccessContext, quantity, request, useResource } from '../warehouse/api';
import { Empty, Feedback, Loading, Table } from '../warehouse/ui';
import { inventoryApi, type InventoryPosition } from './api';

const endpoint = inventoryApi + '/adjustments';
const reasons = {
  CYCLE_COUNT: 'Cycle count',
  DAMAGE_WRITEOFF: 'Damage write-off',
  OPENING_BALANCE: 'Opening balance',
  STOCK_RECONCILIATION: 'Stock reconciliation',
} as const;

type Adjustment = {
  id: number;
  sku: string;
  warehouseCode: string;
  bin: string;
  quantityDelta: number;
  reason: keyof typeof reasons;
  reference: string;
  status: 'PENDING' | 'APPROVED' | 'REJECTED';
  createdBy: string;
};

export default function StockAdjustments({ position, canApprove, subject, clearPosition, reloadStock }: {
  position?: InventoryPosition;
  canApprove: boolean;
  subject: string;
  clearPosition: () => void;
  reloadStock: () => void;
}) {
  const token = useContext(AccessContext);
  const adjustments = useResource<Adjustment[]>(endpoint);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<Error>();
  const attempt = useRef<{ body: string; key: string }>(null);

  async function propose(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!position || busy) return;
    const fields = new FormData(event.currentTarget);
    const body = JSON.stringify({
      positionId: position.id,
      quantityDelta: Number(fields.get('quantity')),
      reason: fields.get('reason'),
      reference: fields.get('reference'),
      unavailableAdjustment: fields.has('unavailable'),
    });
    if (attempt.current?.body !== body) attempt.current = { body, key: crypto.randomUUID() };
    setBusy(true);
    setError(undefined);
    try {
      await request<Adjustment>(endpoint, token, {
        method: 'POST',
        headers: { 'Idempotency-Key': attempt.current.key },
        body,
      });
      attempt.current = null;
      clearPosition();
      adjustments.reload();
    } catch (failure) {
      setError(failure as Error);
    } finally {
      setBusy(false);
    }
  }

  async function review(adjustment: Adjustment, decision: 'approve' | 'reject') {
    setBusy(true);
    setError(undefined);
    try {
      await request<Adjustment>(`${endpoint}/${adjustment.id}/${decision}`, token, { method: 'POST' });
      adjustments.reload();
      reloadStock();
    } catch (failure) {
      setError(failure as Error);
    } finally {
      setBusy(false);
    }
  }

  return <>
    {position && <form className="panel form-panel" key={position.id} onSubmit={propose}>
      <div className="panel-header"><h2>Request adjustment for {position.sku}</h2>
        <button type="button" className="button" onClick={clearPosition} disabled={busy}>Cancel</button></div>
      <p className="section-note">A second operator must approve this request before stock changes.</p>
      <div className="form-grid">
        <label className="field"><span>Quantity change ({position.unit})</span>
          <input type="number" name="quantity" step={['m', 'kg'].includes(position.unit) ? '0.001' : '1'} required />
        </label>
        <label className="field"><span>Reason</span><select name="reason">
          {Object.entries(reasons).map(([code, label]) => <option key={code} value={code}>{label}</option>)}
        </select></label>
        <label className="field"><span>Reference</span><input name="reference" maxLength={120} required /></label>
        <label className="checkbox"><input type="checkbox" name="unavailable" />Adjust physical and unavailable stock together</label>
      </div>
      <button type="submit" className="button primary" disabled={busy}>Submit for approval</button>
    </form>}
    <section className="panel">
      <div className="panel-header"><h2>Stock adjustment requests</h2></div>
      {error && <Feedback error={error} />}
      {adjustments.loading && <Loading />}
      {adjustments.error && <Feedback error={adjustments.error} retry={adjustments.reload} />}
      {adjustments.value && (adjustments.value.length ? <Table label="Stock adjustment requests"
        headers={['Stock position', 'Quantity change', 'Reason and reference', 'Requested by', 'Status', 'Actions']}>
        {adjustments.value.map((item) => <tr key={item.id}>
          <td>{item.sku}<small>{item.warehouseCode} · {item.bin}</small></td>
          <td>{quantity(item.quantityDelta)}</td>
          <td>{reasons[item.reason]}<small>{item.reference}</small></td>
          <td>{item.createdBy}</td><td>{item.status.toLowerCase()}</td>
          <td>{canApprove && item.status === 'PENDING' && item.createdBy !== subject && <div className="actions">
            <button type="button" className="button primary" onClick={() => review(item, 'approve')} disabled={busy}>Approve</button>
            <button type="button" className="button danger" onClick={() => review(item, 'reject')} disabled={busy}>Reject</button>
          </div>}</td>
        </tr>)}
      </Table> : <Empty>No stock adjustment requests in your scope.</Empty>)}
    </section>
  </>;
}
