import { useContext, useRef, useState, type FormEvent } from 'react';
import { useParams } from 'react-router-dom';
import { AccessContext, apiResponse, quantity, request, timestamp, useResource } from '../warehouse/api';
import { BackLink, Empty, Feedback, Loading, PageHeading, Table } from '../warehouse/ui';
import { type Action, type ReceiptLine, type TransferDetail, actionLabels, transferApi } from './api';
import { TransferStatus } from './TransferList';

const outcomes = ['received', 'damaged', 'missing'] as const;

export default function TransferDetails() {
  const { id } = useParams();
  return <TransferPage key={id} path={transferApi + '/' + id} />;
}

function TransferPage({ path }: { path: string }) {
  const token = useContext(AccessContext);
  const detail = useResource<TransferDetail>(path);
  const [latest, setLatest] = useState<TransferDetail>();
  const [selectedAction, setSelectedAction] = useState<Action>();
  const [working, setWorking] = useState(false);
  const [error, setError] = useState<Error>();
  const receiptAttempt = useRef<{ payload: string; key: string } | null>(null);
  if (detail.error) return <Feedback error={detail.error} retry={detail.reload} />;
  const data = latest ?? detail.value;
  if (!data) return <Loading />;

  const transfer = data.transfer;
  const shipmentStarted = ['DISPATCHED', 'IN_TRANSIT'].includes(transfer.status);
  const needsNote = selectedAction === 'REJECT' || selectedAction === 'DISPATCH';

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!selectedAction) return;
    const form = new FormData(event.currentTarget);
    const options: RequestInit = { method: 'POST' };
    if (selectedAction === 'RECEIVE') {
      const items: ReceiptLine[] = data!.items.filter((item) => item.outstanding > 0).map((item) => ({
        itemId: item.id, received: Number(form.get('received-' + item.id)), damaged: Number(form.get('damaged-' + item.id)),
        missing: Number(form.get('missing-' + item.id)),
      })).filter((line) => outcomes.some((outcome) => line[outcome] > 0));
      if (!items.length) {
        setError(new Error('Enter a positive quantity for at least one receipt line.'));
        return;
      }
      const payload = JSON.stringify({ items });
      if (receiptAttempt.current?.payload !== payload) {
        receiptAttempt.current = { payload, key: crypto.randomUUID() };
      }
      options.headers = { 'Idempotency-Key': receiptAttempt.current.key };
      options.body = payload;
    } else if (needsNote) {
      options.body = JSON.stringify({ detail: String(form.get('detail')).trim() });
    }
    setError(undefined);
    setWorking(true);
    try {
      const result = await request<TransferDetail>(path + '/' + selectedAction.toLowerCase().replaceAll('_', '-'), token, options);
      setLatest(result);
      setSelectedAction(undefined);
      receiptAttempt.current = null;
    } catch (failure) {
      setError(failure as Error);
    } finally {
      setWorking(false);
    }
  }

  async function download() {
    setError(undefined);
    try {
      const response = await apiResponse(path + '/document', token);
      const href = URL.createObjectURL(await response.blob());
      const link = document.createElement('a');
      link.href = href;
      link.download = 'TR-' + transfer.id + '.txt';
      link.click();
      window.setTimeout(() => URL.revokeObjectURL(href), 1000);
    } catch (failure) {
      setError(failure as Error);
    }
  }

  return <>
    <BackLink to="/transfers">Stock transfers</BackLink>
    <PageHeading title={'Transfer TR-' + transfer.id} description={transfer.source + ' → ' + transfer.destination}
      action={<button type="button" className="button" onClick={download}>Download transfer document</button>} />
    {error && <Feedback error={error} />}
    <section className="panel info-panel" aria-labelledby="transfer-info">
      <div className="panel-title"><h2 id="transfer-info">Transfer details</h2><TransferStatus status={transfer.status} /></div>
      <dl className="site-fields">
        <div><dt>Destination bin</dt><dd>{transfer.destinationBin}</dd></div>
        <div><dt>Requested by</dt><dd>{transfer.createdBy}</dd></div>
        <div><dt>Reason</dt><dd>{transfer.reason}</dd></div>
        <div><dt>Dispatch reference</dt><dd>{transfer.dispatchReference ?? '—'}</dd></div>
      </dl>
      {data.actions.length > 0 && <div className="actions transfer-actions">
        {data.actions.map((action) => <button type="button" className={'button ' + (action === selectedAction ? 'primary' : '')}
          key={action} disabled={working} aria-expanded={action === selectedAction}
          onClick={() => { setError(undefined); setSelectedAction(action); }}>{actionLabels[action]}</button>)}
      </div>}
      {selectedAction && <form className="transfer-action-form" key={selectedAction} onSubmit={submit}>
        {needsNote && <label className="field"><span>{selectedAction === 'REJECT' ? 'Rejection reason' : 'Dispatch reference'}</span>
          <input name="detail" required maxLength={selectedAction === 'REJECT' ? 500 : 120} />
        </label>}
        {selectedAction === 'RECEIVE' && <Table label="Receipt quantities" headers={['Material', 'In transit', 'Received in good condition', 'Damaged', 'Missing']}>
          {data.items.filter((item) => item.outstanding > 0).map((item) => <tr key={item.id}>
            <td>{item.material}<small>{item.sku} · {item.sourceBin}</small></td><td>{quantity(item.outstanding)} {item.unit}</td>
            {outcomes.map((outcome) => <td key={outcome}><input type="number" name={outcome + '-' + item.id}
              min={0} max={item.outstanding} step={item.unit === 'each' ? 1 : 0.001}
              aria-label={outcome + ' for ' + item.sku + ' from ' + item.sourceBin} /></td>)}
          </tr>)}
        </Table>}
        <div className="actions">
          <button type="button" className="button" disabled={working} onClick={() => setSelectedAction(undefined)}>Back</button>
          <button className="button primary" disabled={working}>{working ? 'Saving…' : 'Confirm ' + actionLabels[selectedAction].toLowerCase()}</button>
        </div>
      </form>}
    </section>
    <section className="panel" aria-labelledby="transfer-materials">
      <div className="panel-header"><h2 id="transfer-materials">Materials</h2></div>
      <Table label="Transfer materials" headers={['Material', 'Source bin', 'Requested', 'In transit', 'Received', 'Damaged', 'Missing']}>
        {data.items.map((item) => <tr key={item.id}><td><strong>{item.material}</strong><small>{item.sku}</small></td>
          <td>{item.sourceBin}</td><td>{quantity(item.quantity)} {item.unit}</td>
          <td>{quantity(shipmentStarted ? item.outstanding : 0)}</td><td>{quantity(item.received)}</td>
          <td>{quantity(item.damaged)}</td><td>{quantity(item.missing)}</td></tr>)}
      </Table>
    </section>
    <section className="panel" aria-labelledby="transfer-history">
      <div className="panel-header"><h2 id="transfer-history">Transfer history</h2></div>
      {data.events.length ? <Table label="Transfer history" headers={['Date', 'Action', 'Actor', 'Details']}>
        {data.events.map((event, index) => <tr key={index}><td>{timestamp(event.occurredAt)}</td>
          <td>{event.action === 'CREATE' ? 'Created draft' : actionLabels[event.action as Action]}</td>
          <td>{event.actor}</td><td>{event.detail ?? '—'}</td></tr>)}
      </Table> : <Empty>No transfer activity has been recorded.</Empty>}
      {data.receipts.map((receipt) => <details className="transfer-receipt" key={receipt.id}>
        <summary>Receipt R-{receipt.id} · {timestamp(receipt.occurredAt)}</summary>
        <Table label={'Receipt R-' + receipt.id} headers={['Material', 'Received', 'Damaged', 'Missing']}>
          {receipt.items.map((item) => <tr key={item.itemId}><td>{data.items.find((entry) => entry.id === item.itemId)?.sku}</td>
            <td>{quantity(item.received)}</td><td>{quantity(item.damaged)}</td><td>{quantity(item.missing)}</td></tr>)}
        </Table>
      </details>)}
    </section>
  </>;
}
