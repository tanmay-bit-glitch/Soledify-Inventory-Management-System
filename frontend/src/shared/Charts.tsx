import { quantity } from '../warehouse/api';
import { pieSlices, share, type Slice } from './chartData';

export function PieChart({ title, items, unit }: { title: string; items: Slice[]; unit: string }) {
  const slices = pieSlices(items);
  const total = slices.reduce((sum, slice) => sum + slice.value, 0);
  return <figure className="panel data-chart">
    <figcaption><h2>{title}</h2></figcaption>
    {total > 0 ? <div className="pie-layout">
      <svg viewBox="0 0 100 100" aria-hidden="true">
        {slices.filter(slice => slice.value > 0).map(slice =>
          <path key={slice.label} d={slice.path} fill={slice.color}><title>{slice.label} · {share.format(slice.fraction)}</title></path>)}
      </svg>
      <div><strong>{quantity(total)} {unit}</strong>
        <ul className="pie-legend">{slices.map(slice => <li key={slice.label}>
          <i aria-hidden="true" style={{ backgroundColor: slice.color }} />
          <span>{slice.label}{slice.detail && <small>{slice.detail}</small>}</span>
          <span>{quantity(slice.value)} · {share.format(slice.fraction)}</span>
        </li>)}</ul>
      </div>
    </div> : <p className="empty">{items.some(item => item.value < 0) ? 'A percentage breakdown is unavailable for negative balances.' : 'No ' + unit + ' to chart.'}</p>}
  </figure>;
}

export function ScoreChart({ title, scores }: { title: string; scores: { id: number; name: string; value: number }[] }) {
  const ranked = [...scores].sort((a, b) => b.value - a.value || a.name.localeCompare(b.name)).slice(0, 5);
  const max = Math.max(100, ...ranked.map(row => row.value));
  return <figure className="panel data-chart"><figcaption><h2>{title}</h2></figcaption>
    {ranked.length === 0 ? <p className="empty">No scores available.</p> : <ul className="score-list">
      {ranked.map(row => <li key={row.id}><span>{row.name}</span><span className="bar-track" aria-hidden="true">
        <i className="bar-fill" style={{ width: (100 * row.value / max) + '%' }} /></span><strong>{quantity(row.value)}</strong></li>)}
    </ul>}
  </figure>;
}
