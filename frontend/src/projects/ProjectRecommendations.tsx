import { useContext, useState, type FormEvent } from 'react';
import { useParams } from 'react-router-dom';
import { AccessContext, type Page, quantity, queryPath, request, timestamp, useResource } from '../warehouse/api';
import { BackLink, Empty, Feedback, Loading, PageHeading, Pagination, Table } from '../warehouse/ui';

type Comparison = { field: string; requested: string | null; alternative: string | null; required: boolean; differs: boolean };
type Candidate = {
  variantId: number; sku: string; material: string; manufacturer: string; compatibilityStatus: string;
  comparison: Comparison[]; differences: string[]; warehouses: { id: number; code: string; name: string; available: number }[];
  available: number; preferredAvailable: number; price: number | null; priceDifference: number | null; currency: string | null;
  reason: string; approvalRequired: boolean;
};
type Results = {
  requested: { sku: string; material: string; unit: string }; completeProfile: boolean; warehouseScopeAvailable: boolean;
  canRequest: boolean; canReview: boolean; requestedPrice: number | null; requestedCurrency: string | null; candidates: Candidate[];
};
type Review = {
  id: number; candidateVariantId: number; sourceSku: string; candidateSku: string; state: 'PENDING' | 'APPROVED' | 'REJECTED';
  comparison: Comparison[]; requestedBy: string; requestedAt: string; reviewedBy: string | null; reviewedAt: string | null;
  reviewNote: string | null;
};

const label = { PENDING: 'Pending review', APPROVED: 'Approved', REJECTED: 'Rejected' } as const;

function money(value: number | null, currency: string | null) {
  if (value === null || !currency) return 'Unavailable';
  return currency + ' ' + quantity(value);
}

export default function ProjectRecommendations() {
  const { id, lineId } = useParams();
  return <RecommendationsPage key={id + ':' + lineId} id={id!} lineId={lineId!} />;
}

function RecommendationsPage({ id, lineId }: { id: string; lineId: string }) {
  const base = '/api/projects/' + id + '/bom/' + lineId + '/recommendations';
  const token = useContext(AccessContext);
  const result = useResource<Results>(base);
  const [page, setPage] = useState(0);
  const reviews = useResource<Page<Review>>(queryPath(base + '/reviews', { page }));
  const [selected, setSelected] = useState<Candidate>();
  const [selectedReview, setSelectedReview] = useState<Review>();
  const [working, setWorking] = useState(false);
  const [error, setError] = useState<Error>();
  const [notice, setNotice] = useState('');

  async function requestReview(variantId: number) {
    setWorking(true);
    setError(undefined);
    setNotice('');
    try {
      const review = await request<Review>(base + '/reviews', token, {
        method: 'POST', body: JSON.stringify({ candidateVariantId: variantId }),
      });
      setSelectedReview(review);
      setNotice(review.state === 'APPROVED' ? 'This comparison already has an approval.' : 'Review request recorded.');
      setPage(0);
      reviews.reload();
    } catch (failure) { setError(failure as Error); }
    finally { setWorking(false); }
  }

  async function decide(event: FormEvent<HTMLFormElement>, reviewId: number) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    setWorking(true);
    setError(undefined);
    setNotice('');
    try {
      const review = await request<Review>(base + '/reviews/' + reviewId + '/decision', token, {
        method: 'POST', body: JSON.stringify({ outcome: data.get('outcome'), note: data.get('note') }),
      });
      setSelectedReview(review);
      setNotice('Engineering decision recorded.');
      reviews.reload();
    } catch (failure) { setError(failure as Error); }
    finally { setWorking(false); }
  }

  return <>
    <BackLink to={'/projects/' + id + '/bom'}>Bill of materials</BackLink>
    <PageHeading title="Product recommendations" description={result.value?.requested.sku} />
    {result.loading && <Loading />}
    {result.error && <Feedback error={result.error} retry={result.reload} />}
    {error && <Feedback error={error} />}
    {notice && <p role="status">{notice}</p>}
    {result.value && <>
      <section className="panel info-panel">
        <h2>{result.value.requested.material}</h2>
        <p>Requested SKU {result.value.requested.sku} · Catalog unit price {money(result.value.requestedPrice, result.value.requestedCurrency)}</p>
      </section>
      <section className="panel">
        <div className="panel-header"><h2>Catalog matches</h2></div>
        {!result.value.completeProfile ? <Empty>This SKU needs a complete structured technical profile before it can be matched.</Empty>
          : result.value.candidates.length ? <Table label="Catalog matches" headers={['Alternative', 'Compatibility', 'Visible stock', 'Unit price difference', 'Why suggested', 'Actions']}>
            {result.value.candidates.map((candidate) => <tr key={candidate.variantId}>
              <td><strong>{candidate.sku}</strong><small>{candidate.material} · {candidate.manufacturer}</small></td>
              <td>{candidate.compatibilityStatus === 'CATALOG_MATCH' ? 'Catalog match' : candidate.compatibilityStatus}
                {candidate.approvalRequired && <small>Engineering approval required</small>}</td>
              <td>{result.value?.warehouseScopeAvailable ? quantity(candidate.available) + ' ' + result.value.requested.unit : 'Unavailable'}</td>
              <td>{money(candidate.priceDifference, candidate.currency)}</td><td>{candidate.reason}</td>
              <td><div className="actions"><button className="button" type="button" onClick={() => setSelected(candidate)}>Compare</button>
                {result.value?.canRequest && <button className="button primary" type="button" disabled={working}
                  onClick={() => requestReview(candidate.variantId)}>Request review</button>}</div></td>
            </tr>)}
          </Table> : <Empty>There are no alternatives that pass the required checks for this SKU.</Empty>}
      </section>
      {selected && <section className="panel info-panel">
        <div className="panel-title"><h2>Compare {selected.sku}</h2><button className="button" type="button" onClick={() => setSelected(undefined)}>Close comparison</button></div>
        <p>Catalog unit price {money(selected.price, selected.currency)}</p>
        {selected.differences.length > 0 && <p>Fields that differ include {selected.differences.join(', ')}.</p>}
        <ComparisonTable rows={selected.comparison} />
        <h3>Available by warehouse</h3>
        {selected.warehouses.length ? <Table label="Alternative stock" headers={['Warehouse', 'Available']}>{selected.warehouses.map((site) =>
          <tr key={site.id}><td>{site.code} · {site.name}</td><td>{quantity(site.available)} {result.value?.requested.unit}</td></tr>)}</Table>
          : <Empty>{result.value.warehouseScopeAvailable ? 'No stock is available at visible warehouses.' : 'Warehouse stock is unavailable within your access scope.'}</Empty>}
      </section>}
      <section className="panel">
        <div className="panel-header"><h2>Engineering reviews</h2></div>
        {reviews.loading && <Loading />}
        {reviews.error && <Feedback error={reviews.error} retry={reviews.reload} />}
        {reviews.value && <>
          {reviews.value.items.length ? <Table label="Engineering reviews" headers={['Alternative', 'State', 'Requested by', 'Reviewed by', 'Action']}>
            {reviews.value.items.map((review) => <tr key={review.id}>
              <td>{review.candidateSku}</td><td>{label[review.state]}</td><td>{review.requestedBy}<small>{timestamp(review.requestedAt)}</small></td>
              <td>{review.reviewedBy ?? '—'}{review.reviewedAt && <small>{timestamp(review.reviewedAt)}</small>}</td>
              <td><button className="button" type="button" onClick={() => setSelectedReview(review)}>View review</button></td>
            </tr>)}
          </Table> : <Empty>No engineering reviews have been requested.</Empty>}
          <Pagination data={reviews.value} onPage={setPage} />
        </>}
      </section>
      {selectedReview && <section className="panel info-panel">
        <div className="panel-title"><h2>Review {selectedReview.candidateSku}</h2>
          <button className="button" type="button" onClick={() => setSelectedReview(undefined)}>Close review</button></div>
        <p>{label[selectedReview.state]} · {selectedReview.sourceSku} → {selectedReview.candidateSku}</p>
        {selectedReview.reviewNote && <p>{selectedReview.reviewNote}</p>}
        <ComparisonTable rows={selectedReview.comparison} />
        {selectedReview.state === 'PENDING' && result.value.canReview && <form className="transfer-action-form"
          key={selectedReview.id} onSubmit={(event) => decide(event, selectedReview.id)}>
          <p>Record the engineering decision. Apply any approved substitution to the BOM separately.</p>
          <div className="form-grid">
            <label className="field"><span>Decision</span><select name="outcome" defaultValue="" required>
              <option value="" disabled>Select decision</option><option value="APPROVE">Approve</option><option value="REJECT">Reject</option>
            </select></label>
            <label className="field"><span>Review note</span><input name="note" maxLength={500} required /></label>
          </div>
          <div className="actions end"><button className="button primary" disabled={working}>Save decision</button></div>
        </form>}
      </section>}
    </>}
  </>;
}

function ComparisonTable({ rows }: { rows: Comparison[] }) {
  return <Table label="Specification comparison" headers={['Specification', 'Requested', 'Alternative', 'Check']}>
    {rows.map((row) => <tr key={row.field}>
      <td>{row.field}</td><td>{row.requested ?? 'Unavailable'}</td><td>{row.alternative ?? 'Unavailable'}</td>
      <td>{row.required ? 'Required' : row.differs ? 'Different' : '—'}</td>
    </tr>)}
  </Table>;
}
