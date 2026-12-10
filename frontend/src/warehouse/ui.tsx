import type { ReactNode } from 'react';
import { AlertCircle, ChevronLeft, ChevronRight, Search } from 'lucide-react';
import { Link } from 'react-router-dom';
import type { Page } from './api';
import { quantity } from './api';

export function PageHeading({ title, description, action, featured = false }: {
  title: string;
  description?: string;
  action?: ReactNode;
  featured?: boolean;
}) {
  return <div className={featured ? 'page-heading featured-heading' : 'page-heading'}>
    <div><h1>{title}</h1>{description && <p>{description}</p>}</div>
    {action}
  </div>;
}

export function BackLink({ to, children }: { to: string; children: ReactNode }) {
  return <Link className="back-link" to={to}><ChevronLeft size={16} aria-hidden="true" />{children}</Link>;
}

export function Feedback({ error, retry }: { error: Error; retry?: () => void }) {
  return <div className="feedback feedback-error" role="alert">
    <AlertCircle size={18} aria-hidden="true" />
    <div>{error.message}{retry && <button type="button" className="text-button error-retry" onClick={retry}>Try again</button>}</div>
  </div>;
}

export function Loading({ children = 'Loading…' }: { children?: ReactNode }) {
  return <div className="feedback" role="status"><span className="load-dot" aria-hidden="true" />{children}</div>;
}

export function Empty({ children }: { children: ReactNode }) {
  return <p className="empty">{children}</p>;
}

export function SearchField({ label, value, onChange }: { label: string; value: string; onChange: (value: string) => void }) {
  return <label className="search-field">
    <Search size={17} aria-hidden="true" />
    <input aria-label={label} placeholder={label} type="search" value={value} maxLength={120}
      onChange={(event) => onChange(event.target.value)} />
  </label>;
}

export function Pagination({ data, onPage }: { data: Page<unknown>; onPage: (page: number) => void }) {
  const from = data.total ? data.page * data.size + 1 : 0;
  const to = Math.min((data.page + 1) * data.size, data.total);
  return <nav className="pagination" aria-label="Table pagination">
    <span>{quantity(from)}–{quantity(to)} of {quantity(data.total)}</span>
    <div>
      <button className="button button-icon" type="button" onClick={() => onPage(data.page - 1)}
        disabled={data.page === 0} aria-label="Previous page"><ChevronLeft size={17} aria-hidden="true" /></button>
      <button className="button button-icon" type="button" onClick={() => onPage(data.page + 1)}
        disabled={to >= data.total} aria-label="Next page"><ChevronRight size={17} aria-hidden="true" /></button>
    </div>
  </nav>;
}

export function Status({ active }: { active: boolean }) {
  return <span className={active ? 'status active' : 'status'}><span aria-hidden="true" />{active ? 'Active' : 'Inactive'}</span>;
}

export function Percent({ value }: { value: number | null }) {
  if (value === null) return <span className="muted">Unconfigured</span>;
  return <div className="percent">
    <progress aria-label="Warehouse utilization" value={value} max={100} />
    <span>{quantity(value)}%</span>
  </div>;
}

export function Table({ label, headers, children }: { label: string; headers: string[]; children: ReactNode }) {
  return <div className="table-scroll" tabIndex={0} role="region" aria-label={label}>
    <table>
      <caption className="sr-only">{label}</caption>
      <thead><tr>{headers.map((header) => <th key={header} scope="col">{header}</th>)}</tr></thead>
      <tbody>{children}</tbody>
    </table>
  </div>;
}
