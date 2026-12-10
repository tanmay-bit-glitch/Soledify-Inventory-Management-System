import { formatMoney } from '../shared/exportDownload';
import { quantity } from '../warehouse/api';

type Day = { date: string; orderCount: number; revenue: number };

export default function SalesTrend({ days }: { days: Day[] }) {
  const first = days[0];
  const last = days[days.length - 1];
  const peak = Math.max(0, ...days.map(day => day.revenue));
  const dayNumber = (date: string) => Date.parse(date + 'T00:00:00Z') / 86400000;
  const span = first ? dayNumber(last.date) - dayNumber(first.date) + 1 : 1;
  const width = 640;
  const step = width / span;
  const barWidth = Math.min(36, step * 0.8);
  return <figure className="panel data-chart sales-trend">
    <figcaption><h2>Daily sales order value</h2><p className="muted">Non-cancelled orders by order date</p></figcaption>
    {first ? <>
      <div className="trend-plot">
        <div className="trend-axis"><span>{formatMoney(peak)}</span><span>₹0</span></div>
        <svg viewBox={`0 0 ${width} 100`} preserveAspectRatio="none" aria-hidden="true">
          {[0, 50, 100].map(y => <line key={y} x1="0" x2={width} y1={y} y2={y} stroke="#c5d2c6" />)}
          {days.map(day => {
            const height = peak ? 100 * day.revenue / peak : 0;
            const x = (dayNumber(day.date) - dayNumber(first.date) + 0.5) * step;
            return <rect key={day.date} x={x - barWidth / 2} width={barWidth} y={100 - height} height={height} fill="#37775b">
              <title>{day.date} · {formatMoney(day.revenue)} · {day.orderCount} orders</title>
            </rect>;
          })}
        </svg>
      </div>
      <div className={'trend-dates' + (span === 1 ? ' single' : '')}><span>{first.date}</span>{span > 1 && <span>{last.date}</span>}</div>
      <details><summary>Daily figures</summary>
        <div className="table-wrap"><table><thead><tr><th>Date</th><th>Orders</th><th>Order value</th></tr></thead>
          <tbody>{days.map(day => <tr key={day.date}><td>{day.date}</td><td>{quantity(day.orderCount)}</td><td>{formatMoney(day.revenue)}</td></tr>)}</tbody>
        </table></div>
      </details>
    </> : <p className="empty">No sales orders in this period.</p>}
  </figure>;
}
